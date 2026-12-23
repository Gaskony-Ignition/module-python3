// Item 2: system.python3.* called from project scripts on a real gateway. Each script in the
// Py3Fixture project calls the function and writes what it got back to /tmp/py3-proof inside the
// gateway container; this suite reads those files, so the result is checked where it landed.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login } = require('../lib/gateway');
const { OUT } = require('../fixtures/project');

const proof = (name) => env.readFile(`${OUT}/${name}.txt`);
// Stale files from an earlier run on a reused gateway must not count.
const clear = (...names) => env.exec(`rm -f ${names.map((n) => `${OUT}/${n}.txt`).join(' ')}`);
const num = (s) => Number(JSON.parse(s));

test('a gateway timer script calls callScript and gets the script result', async () => {
  clear('timer-callScript');
  const v = await env.waitFor(() => proof('timer-callScript'), 'timer proof file');
  assert.equal(num(v), 3);
});

test('a tag-change script calls callScript and gets the script result', async () => {
  clear('tag-change-callScript');
  const v = await env.waitFor(() => proof('tag-change-callScript'), 'tag-change proof file', 90);
  assert.equal(num(v), 15);
});

test('a Perspective event script runs callScript, exec, eval and callModule', async () => {
  clear('perspective-callScript', 'perspective-exec', 'perspective-eval', 'perspective-callModule');
  const browser = await chromium.launch();
  try {
    const ctx = await browser.newContext({ viewport: { width: 1366, height: 640 } });
    const page = await ctx.newPage();
    await page.goto(`${env.url}/data/perspective/client/Py3Fixture/call`, { waitUntil: 'load' });
    for (const name of ['CallScript', 'Exec', 'Eval', 'CallModule']) {
      await page.getByRole('button', { name }).click({ timeout: 30000 });
    }
    const want = { 'perspective-callScript': 42, 'perspective-exec': 42, 'perspective-eval': 42, 'perspective-callModule': 42 };
    for (const [file, n] of Object.entries(want)) {
      const v = await env.waitFor(() => proof(file), file);
      assert.equal(num(v), n, `${file} wrote ${v}`);
    }
  } finally { await browser.close(); }
});
