// The scripts folder as a symbolic link, re-pointed, broken, swapped or replaced while the gateway runs: made with docker
// exec, then read back through the REST list and save routes and the files on disk. The real folder is moved aside for the
// file and put back after. The same folder at a gateway start is in suites-download/scripts-restart.test.js.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { SCRIPTS, TARGETS: T, session, sh, moveScriptsAside, restoreScripts, point } = require('../lib/scripts');

let s;
test.before(async () => { s = await session(); moveScriptsAside(); });
test.after(async () => {
  restoreScripts();
  await s.listed('Fixture/add');
  await s.browser.close();
});

test('scripts folder link: its scripts are listed, later ones seen, a save lands in the target, and a link made again is followed', async () => {
  sh(`mkdir -p ${T}/a && echo 'result = 1' > ${T}/a/here.py`);
  point(`${T}/a`);
  await s.listed('here');
  sh(`mkdir ${T}/a/Later && echo 'result = 1' > ${T}/a/Later/added.py`);
  await s.listed('Later/added');
  await s.saved({ name: 'saved', code: 'result = 2' });
  assert.equal(env.readFile(`${T}/a/saved.py`), 'result = 2');
  sh(`rm ${SCRIPTS}`);
  await s.empty();
  sh(`mkdir ${T}/b && echo 'result = 3' > ${T}/b/other.py && ln -s ${T}/b ${SCRIPTS}`);
  await s.listed('other');
  assert.deepEqual(await s.listing(), ['other']);
});

test('scripts link re-pointed: a save just after lands in the new target; the target removed and made again is listed, watched and saved into', async () => {
  sh(`mkdir ${T}/one ${T}/two && echo 'result = 1' > ${T}/one/one.py && echo 'result = 2' > ${T}/two/two.py`);
  point(`${T}/one`);
  await s.listed('one');
  sh(`ln -sfn ${T}/two ${SCRIPTS}`);
  await s.saved({ name: 'after', code: 'result = 3' });
  assert.equal(env.readFile(`${T}/two/after.py`), 'result = 3');
  assert.equal(env.readFile(`${T}/one/after.py`), null);
  assert.deepEqual(await s.listing(), ['after', 'two']);
  sh(`rm -rf ${T}/two`);
  await s.empty();
  sh(`mkdir ${T}/two && echo 'result = 4' > ${T}/two/made.py`);
  await s.listed('made');
  sh(`echo 'result = 5' > ${T}/two/later.py`);
  await s.listed('later');
  await s.saved({ name: 'again', code: 'result = 6' });
  assert.equal(env.readFile(`${T}/two/again.py`), 'result = 6');
});

test('dangling or looping scripts link: a save is refused with the reason, and the folder is picked up once the link leads to one', async () => {
  point(`${T}/nowhere`);
  await s.empty();
  await s.refused({ name: 'x', code: 'result = 1' }, /Nothing was saved: .*cannot be followed to a folder \(its target is missing\)/);
  assert.equal(env.exec(`test -e ${T}/nowhere`).status, 1, 'a refused save made the target');
  sh(`mkdir ${T}/nowhere && echo 'result = 1' > ${T}/nowhere/back.py`);
  await s.listed('back');
  await s.saved({ name: 'x', code: 'result = 1' });
  point(`${T}/loop`);
  sh(`ln -s ${SCRIPTS} ${T}/loop`);
  await s.empty();
  await s.refused({ name: 'x', code: 'result = 1' }, /Nothing was saved: .*cannot be followed to a folder/);
  sh(`rm ${T}/loop && mkdir ${T}/loop && echo 'result = 1' > ${T}/loop/mended.py`);
  await s.listed('mended');
});

test('a save into a folder of the tree that is a link is refused and writes nothing, wherever the link points', async () => {
  sh(`rm -rf ${SCRIPTS} && mkdir -p ${SCRIPTS}/Real ${T}/outside && ln -s ${T}/outside ${SCRIPTS}/Out && ln -s ${SCRIPTS}/Real ${SCRIPTS}/Alias`);
  for (const folderPath of ['Out', 'Alias']) {
    await s.refused({ name: 'x', code: 'result = 1', folderPath }, new RegExp(`Nothing was saved: folder '${folderPath}' is a symbolic link`));
  }
  assert.equal(sh(`ls -A ${T}/outside`), '');
  assert.equal(sh(`ls -A ${SCRIPTS}/Real`), '');
});

test('scripts link chains: the target\'s parent made again and a middle link re-pointed are followed; a link to a file refuses a save', async () => {
  sh(`mkdir -p ${T}/p/t && echo 'result = 1' > ${T}/p/t/first.py`);
  point(`${T}/p/t`);
  await s.listed('first');
  sh(`rm -rf ${T}/p`);
  await s.empty();
  sh(`mkdir -p ${T}/p/t && echo 'result = 1' > ${T}/p/t/again.py`);
  await s.listed('again');
  sh(`mkdir -p ${T}/m1/t ${T}/m2/t && echo 'result = 1' > ${T}/m1/t/m1.py && echo 'result = 2' > ${T}/m2/t/m2.py && ln -s ${T}/m1 ${T}/mid`);
  point(`${T}/mid/t`);
  await s.listed('m1');
  sh(`ln -sfn ${T}/m2 ${T}/mid`);
  await s.listed('m2');
  assert.deepEqual(await s.listing(), ['m2']);
  await s.saved({ name: 'x', code: 'result = 3' });
  assert.equal(env.readFile(`${T}/m2/t/x.py`), 'result = 3');
  sh(`echo text > ${T}/file`);
  point(`${T}/file`);
  await s.empty();
  await s.refused({ name: 'x', code: 'result = 1' }, /Nothing was saved: .*it leads to a file, not a folder/);
  assert.equal(env.readFile(`${T}/file`), 'text\n');
  sh(`rm ${T}/file && mkdir ${T}/file && echo 'result = 1' > ${T}/file/now.py`);
  await s.listed('now');
});

test('scripts folder swapped or replaced: two renames, an empty target made again, a file in its place, and a missing folder made by a save', async () => {
  sh(`mkdir ${T}/sw ${T}/sw.new && echo 'result = 1' > ${T}/sw/old.py && echo 'result = 2' > ${T}/sw.new/new.py`);
  point(`${T}/sw`);
  await s.listed('old');
  sh(`mv ${T}/sw ${T}/sw.old && mv ${T}/sw.new ${T}/sw`);
  await s.listed('new');
  assert.deepEqual(await s.listing(), ['new']);
  sh(`echo 'result = 3' > ${T}/sw/after.py`);
  await s.listed('after');
  sh(`mkdir ${T}/e`);
  point(`${T}/e`);
  await s.empty();
  sh(`rmdir ${T}/e && mkdir ${T}/e && echo 'result = 1' > ${T}/e/in.py`);
  await s.listed('in');
  sh(`rm ${SCRIPTS} && mkdir ${SCRIPTS} && echo 'result = 1' > ${SCRIPTS}/plain.py`);
  await s.listed('plain');
  sh(`rm -rf ${SCRIPTS} && echo text > ${SCRIPTS}`);
  await s.empty();
  await s.refused({ name: 'x', code: 'result = 1' }, /Nothing was saved: .*is a file, not a folder/);
  sh(`rm ${SCRIPTS}`);
  await s.saved({ name: 'made', code: 'result = 4' });
  assert.equal(env.readFile(`${SCRIPTS}/made.py`), 'result = 4');
});
