// Jedi's parse cache on the real gateway: a cache file cut short must not leave completions failing. Each process slot has
// its own folder, so the files one process writes for a new import are planted, empty, in every other folder, and the
// requests that follow reach those processes.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { session, sh } = require('../lib/scripts');

const CACHE = '/usr/local/bin/ignition/data/python3-integration/jc';
const pickles = () => sh(`find ${CACHE} -name '*.pkl'`).split('\n').filter(Boolean);

let s;
test.before(async () => { s = await session(); });
test.after(async () => { await s.browser.close(); });

test('completions still come back when the cache file a process is about to read was cut short', async () => {
  const code = 'import wave\nwave.op';   // a module no other test completes, so no process holds it in memory
  const complete = async () => {
    const r = await s.call('POST', '/completions', { code, line: 2, column: 7 });
    assert.ok((r.json.completions || []).some((c) => c.text === 'open'), r.text);
  };
  // Jedi is installed in the background after start: wait for it on another module
  await env.waitFor(async () => {
    const c = await s.call('POST', '/completions', { code: 'import os\nos.pa', line: 2, column: 5 });
    return (c.json.completions || []).some((x) => x.text === 'path') || null;
  }, 'completions offering os.path', 120);
  const before = new Set(pickles());
  await complete();
  const written = pickles().filter((p) => !before.has(p));
  assert.ok(written.length > 0, 'the completion wrote no cache file under the module data folder');

  const own = written[0].slice(CACHE.length + 1).split('/')[0];
  const others = sh(`ls ${CACHE}`).split('\n').filter((d) => d && d !== own);
  assert.ok(others.length > 0, 'only one process has a cache folder');
  const planted = [];
  for (const folder of others) {
    for (const file of written) {
      const target = `${CACHE}/${folder}/${file.slice(`${CACHE}/${own}/`.length)}`;
      sh(`mkdir -p ${target.slice(0, target.lastIndexOf('/'))} && : > ${target}`);
      planted.push(target);
    }
  }
  // the pool serves its processes in turn: twice round reaches every one
  for (let i = 0; i < 2 * (others.length + 1); i++) await complete();
  assert.ok(planted.some((p) => env.exec(`test -s ${p}`).status === 0), 'no process read a planted file');
});
