// Saves against a file system that really refuses: modes and owners set as root with docker exec, on a gateway that runs as
// the ignition user. Each test checks the REST answer and the files on disk, and puts the modes back.
const test = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const env = require('../lib/env');
const { SCRIPTS, session, sh } = require('../lib/scripts');

const F = `${SCRIPTS}/Faults`;

function root(cmd) {
  const r = env.exec(cmd, '0');
  assert.equal(r.status, 0, `as root, ${cmd}: ${r.out}`);
  return r.out.trim();
}
const fails = (cmd) => assert.notEqual(env.exec(cmd).status, 0, `the gateway's user can still: ${cmd}`);

let s;
const mine = async () => (await s.listing()).filter((n) => n.startsWith('Faults/'));
const save = (folderPath, name, code, more = {}) => s.saved({ name, code, folderPath, ...more });
test.before(async () => { s = await session(); });
test.after(async () => {
  try {
    root(`rm -rf ${F}`);
    await env.waitFor(async () => (await mine()).length === 0, 'the Faults scripts gone from the list');
  } finally {
    await s.browser.close();
  }
});

test('a folder the gateway cannot read is left out, the rest is kept and saved, and its scripts are back once it can be read', async () => {
  await save('Faults/Open', 'kept', 'result = 1');
  await save('Faults/Locked', 'hidden', 'result = 2');
  assert.notEqual(sh(`stat -c %u ${F}/Open/kept.py`).trim(), '0', 'the gateway runs as root, which no mode stops');
  const mode = root(`stat -c %a ${F}/Locked`);
  try {
    root(`chmod 000 ${F}/Locked`);
    fails(`cat ${F}/Locked/hidden.py`);
    await save('Faults/Open', 'added', 'result = 3');
    assert.deepEqual(await mine(), ['Faults/Open/added', 'Faults/Open/kept']);
    await s.refused({ name: 'hidden', code: 'result = 4', folderPath: 'Faults/Locked' }, /Faults\/Locked/);
  } finally {
    root(`chmod ${mode} ${F}/Locked`);
  }
  assert.equal(env.readFile(`${F}/Locked/hidden.py`), 'result = 2', 'the unreadable script was changed');
  await save('Faults/Open', 'again', 'result = 5');
  assert.deepEqual(await mine(), ['Faults/Locked/hidden', 'Faults/Open/added', 'Faults/Open/again', 'Faults/Open/kept']);
});

test('a scripts folder the gateway cannot list: a save says it cannot be listed, and the scripts already listed stay', async () => {
  await save('Faults/Root', 'kept', 'result = 1');
  const before = await s.listing();
  const mode = root(`stat -c %a ${SCRIPTS}`);
  try {
    root(`chmod 300 ${SCRIPTS}`);   // passed through and written into, but not listed
    fails(`ls ${SCRIPTS}`);
    await s.refused({ name: 'added', code: 'result = 2', folderPath: 'Faults/Root' }, /could not be read to list it/);
    await s.refused({ name: 'kept', code: 'result = 3', folderPath: 'Faults/Root' }, /could not be read to list it/);
    assert.deepEqual(await s.listing(), before);
    assert.equal(env.readFile(`${F}/Root/added.py`), 'result = 2');
    assert.equal(env.readFile(`${F}/Root/kept.py`), 'result = 3');
  } finally {
    root(`chmod ${mode} ${SCRIPTS}`);
  }
  await save('Faults/Root', 'after', 'result = 4');
  assert.deepEqual(await s.listing(), [...before, 'Faults/Root/added', 'Faults/Root/after'].sort());
});

test('a save whose second file cannot be written is undone, and no new script is left', async () => {
  await save('Faults/Undo', 'other', 'result = 1');
  sh(`mkdir -p ${F}/Undo/blocked.meta.json/in-the-way`);   // a folder where the sidecar goes
  await s.refused({ name: 'blocked', code: 'result = 2', folderPath: 'Faults/Undo' },
    /Is a directory\): blocked\.meta\.json was never written, and blocked\.py was removed again\./);
  assert.equal(env.readFile(`${F}/Undo/blocked.py`), null, 'the .py written before the failure was left');
  assert.ok(!(await mine()).includes('Faults/Undo/blocked'));
});

test('a save whose second file cannot be opened says it was never written, and puts the first back', async () => {
  await save('Faults/Refused', 'keep', 'result = 1');
  const meta = `${F}/Refused/keep.meta.json`;
  const was = env.readFile(meta);
  root(`chown 0:0 ${meta} && chmod 444 ${meta}`);   // readable, not writable
  fails(`test -w ${meta}`);
  await s.refused({ name: 'keep', code: 'result = 2', folderPath: 'Faults/Refused' },
    /keep\.meta\.json was never written, and keep\.py was put back\./);
  assert.equal(env.readFile(`${F}/Refused/keep.py`), 'result = 1', 'the .py was not put back');
  assert.equal(env.readFile(meta), was);
});

test('a save whose undo fails too says the file it could not put back is left as written', async () => {
  const dir = `${F}/Split`;
  await save('Faults/Split', 'other', 'result = 1');
  sh(`mkdir -p ${dir}/stuck.meta.json/in-the-way`);   // the sidecar cannot be written
  // Append-only: files can be made and written in the folder, none removed, so the undo of the new .py fails. Setting the
  // attribute needs a privileged exec; on a host or file system that refuses it, this test fails.
  const attr = (flag) => {
    const r = spawnSync('docker', ['exec', '--privileged', '-u', '0', env.container, 'chattr', flag, dir], { encoding: 'utf8' });
    assert.equal(r.status, 0, `chattr ${flag}: ${r.stderr}`);
  };
  attr('+a');
  try {
    sh(`touch ${dir}/probe`);
    fails(`rm ${dir}/probe`);
    await s.refused({ name: 'stuck', code: 'result = 2', folderPath: 'Faults/Split' },
      /putting back what it wrote failed too: stuck\.py left as written \(in \S*Faults\/Split\); stuck\.meta\.json was never written\./);
    assert.equal(env.readFile(`${dir}/stuck.py`), 'result = 2', 'the file the message names does not hold what was saved');
  } finally {
    attr('-a');
  }
});

test('a move whose old sidecar cannot be removed keeps the new copy and says what to remove', async () => {
  await save('Faults/From', 'mover', 'result = 1');
  // a sticky folder of root's: the gateway's user removes its own .py from it, not root's sidecar
  root(`chown 0:0 ${F}/From ${F}/From/mover.meta.json && chmod 1777 ${F}/From`);
  await s.refused({ name: 'mover', code: 'result = 1', folderPath: 'Faults/To', previousPath: 'Faults/From/mover' },
    /The script was moved from 'Faults\/From\/mover', but the old copy's mover\.meta\.json could not be removed/);
  assert.equal(env.readFile(`${F}/To/mover.py`), 'result = 1');
  assert.equal(env.readFile(`${F}/From/mover.py`), null);
  assert.notEqual(env.readFile(`${F}/From/mover.meta.json`), null);
  const names = await mine();
  assert.ok(names.includes('Faults/To/mover') && !names.includes('Faults/From/mover'), names.join());
});

test('a move whose old folder cannot be removed still moves the script', async () => {
  await save('Faults/Held/From', 'stays', 'result = 1');
  const mode = root(`stat -c %a ${F}/Held`);
  try {
    root(`chmod 555 ${F}/Held`);
    await save('Faults/Moved', 'stays', 'result = 1', { previousPath: 'Faults/Held/From/stays' });
    assert.equal(env.readFile(`${F}/Moved/stays.py`), 'result = 1');
    assert.equal(sh(`ls -A ${F}/Held/From`), '', 'the old folder, left and empty');
    const names = await mine();
    assert.ok(names.includes('Faults/Moved/stays') && !names.includes('Faults/Held/From/stays'), names.join());
  } finally {
    root(`chmod ${mode} ${F}/Held`);
  }
});
