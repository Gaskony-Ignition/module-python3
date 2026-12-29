// What the module does with its scripts folder when it starts: a folder that is a link, a dangling link, and the legacy
// index.json. Each needs a gateway restart, so they are here and not on the main gateway, whose later suites read what
// has built up since its start.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { SCRIPTS, TARGETS: T, sh, restartAndSignIn, moveScriptsAside, restoreScripts, point, writeLegacyIndex, refusedEntries } = require('../lib/scripts');

test('at start, a scripts folder that is a link has its scripts listed, and a save lands in the target', async () => {
  moveScriptsAside();
  let s;
  try {
    sh(`mkdir -p ${T}/start/Sub && echo 'result = 1' > ${T}/start/start.py && echo 'result = 2' > ${T}/start/Sub/sub.py`);
    point(`${T}/start`);
    s = await restartAndSignIn();
    await s.listed('start');
    assert.deepEqual(await s.listing(), ['Sub/sub', 'start']);
    await s.saved({ name: 'x', code: 'result = 3' });
    assert.equal(env.readFile(`${T}/start/x.py`), 'result = 3');
  } finally {
    restoreScripts();
    if (s) await s.browser.close();
  }
});

test('at start, a dangling scripts link keeps the module working: nothing listed, a save refused, picked up once it leads to a folder', async () => {
  moveScriptsAside();
  let s;
  try {
    point(`${T}/nowhere`);
    s = await restartAndSignIn();
    assert.deepEqual(await s.listing(), []);
    await s.refused({ name: 'x', code: 'result = 1' }, /Nothing was saved: .*its target is missing/);
    sh(`mkdir ${T}/nowhere && echo 'result = 1' > ${T}/nowhere/back.py`);
    await s.listed('back');
  } finally {
    restoreScripts();
    if (s) await s.browser.close();
  }
});

test('at start, a legacy index.json is migrated to files: bad and clashing entries are kept aside, a cut-short .py is finished', async () => {
  const entry = (name, folderPath, code) => ({ name, folderPath, code, description: 'from index', author: 'old', version: '1.0' });
  sh(`mkdir -p ${SCRIPTS}/MgOne ${T}/outside && ln -s ${T}/outside ${SCRIPTS}/MgLink`);
  sh(`echo "result = 'kept'" > ${SCRIPTS}/MgOne/Taken.py && printf 'result = 1' > ${SCRIPTS}/MgOne/Cut.py`);
  writeLegacyIndex({
    plain: entry('Plain', 'MgOne', 'result = 1'),
    empty: null,
    wrong: 5,
    twin1: entry('Twin', 'MgOne', 'result = 2'),
    twin2: entry('twin', 'mgone', 'result = 3'),
    other: entry('Other', 'mgONE', 'result = 4'),
    taken: entry('taken', 'MgOne', 'result = 5'),
    cut: entry('Cut', 'MgOne', 'result = 12345'),
    linked: entry('Linked', 'MgLink', 'result = 6'),
  });
  let s;
  try {
    s = await restartAndSignIn();
    await s.listed('MgOne/Plain');
    assert.equal(env.readFile(`${SCRIPTS}/index.json`), null, 'index.json is archived');
    sh(`ls ${SCRIPTS}/index.json.migrated-*`);
    assert.deepEqual(refusedEntries(), ['empty', 'linked', 'taken', 'twin2', 'wrong']);
    assert.equal(env.readFile(`${SCRIPTS}/MgOne/Plain.py`), 'result = 1');
    assert.match(env.readFile(`${SCRIPTS}/MgOne/Plain.meta.json`), /"description": "from index"/);
    assert.equal(env.readFile(`${SCRIPTS}/MgOne/Twin.py`), 'result = 2');
    assert.equal(env.readFile(`${SCRIPTS}/MgOne/Other.py`), 'result = 4', 'one folder, whatever case the entry spelt it in');
    assert.equal(env.readFile(`${SCRIPTS}/MgOne/Taken.py`), "result = 'kept'\n");
    assert.equal(env.readFile(`${SCRIPTS}/MgOne/Cut.py`), 'result = 12345');
    assert.equal(sh(`ls -A ${T}/outside`), '', 'nothing written through the linked folder');
  } finally {
    sh(`rm -rf ${SCRIPTS}/MgOne ${SCRIPTS}/MgLink ${SCRIPTS}/index.json* ${T}`);
    if (s) await s.browser.close();
  }
});
