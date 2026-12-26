// Item 2: system.python3.* called from project scripts on a real gateway. Each script in the
// Py3Fixture project calls the function and writes what it got back to /tmp/py3-proof inside the
// gateway container; this suite reads those files, so the result is checked where it landed.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login } = require('../lib/gateway');
const { OUT, BUTTONS } = require('../fixtures/project');

const proof = (name) => env.readFile(`${OUT}/${name}.txt`);
// Stale files from an earlier run on a reused gateway must not count.
const clear = (...names) => env.exec(`rm -f ${names.map((n) => `${OUT}/${n}.txt`).join(' ')}`);
// What the script wrote, exactly: a Python int must reach Jython as an int ('42'), not a float ('42.0').

test('a gateway timer script calls callScript and gets the script result', async () => {
  clear('timer-callScript');
  const v = await env.waitFor(() => proof('timer-callScript'), 'timer proof file');
  assert.equal(v, '3');
});

test('a tag-change script calls callScript and gets the script result', async () => {
  clear('tag-change-callScript');
  const v = await env.waitFor(() => proof('tag-change-callScript'), 'tag-change proof file', 90);
  assert.equal(v, '15');
});

// What each Perspective button's event script got back from system.python3.<function>.
const EXPECT = {
  CallScript: (v) => assert.equal(v, '42'),
  CallScriptKw: (v) => assert.equal(v, '10'),
  CallScriptVersion: (v) => assert.equal(v, '2'),
  CallScriptBadVersion: (v) => assert.match(v, /^ERROR.*2\.7/s),
  CallScriptMissing: (v) => assert.match(v, /^ERROR.*Script not found/s),
  Exec: (v) => assert.equal(v, '42'),
  ExecVars: (v) => assert.equal(v, '42'),
  ExecError: (v) => assert.match(v, /^ERROR.*boom/s),
  Eval: (v) => assert.equal(v, '42'),
  EvalVars: (v) => assert.equal(v, '42'),
  CallModule: (v) => assert.equal(v, '42.0'),
  IsAvailable: (v) => assert.equal(v, 'true'),
  GetVersion: (v) => assert.match(v, /3\.\d+\.\d+/),
  GetPoolStats: (v) => assert.match(v, /poolSize|totalSize|healthy/i),
  GetAvailableScripts: (v) => assert.match(v, /Fixture\/add|add/),
  GetDistributionInfo: (v) => assert.ok(v.length > 2, v),
  GetExecutionStats: (v) => assert.ok(v.length > 2, v),
  Example: (v) => assert.ok(v.length > 0 && !v.startsWith('ERROR'), v),
  ResizePool: (v) => assert.ok(!v.startsWith('ERROR'), v),
  CheckSyntax: (v) => assert.match(v, /error|line|syntax|never closed|'\('/i),
  GetCompletions: (v) => assert.match(v, /path/),   // os.pa -> path, once jedi is installed (the loop below waits for it)
  GetAvailableVersions: (v) => assert.match(v, /3\.\d+/),
  GetDefaultVersion: (v) => assert.match(v, /3\.\d+/),
};

test('every system.python3 function works from a Perspective event script', async () => {
  assert.deepEqual(Object.keys(EXPECT).sort(), BUTTONS.map((b) => b[0]).sort(), 'EXPECT must cover every fixture button');
  clear(...BUTTONS.map(([n]) => `perspective-${n}`));
  const browser = await chromium.launch();
  try {
    const ctx = await browser.newContext({ viewport: { width: 1366, height: 640 } });
    const page = await ctx.newPage();
    await page.goto(`${env.url}/data/perspective/client/Py3Fixture/call`, { waitUntil: 'load' });
    for (const [name] of BUTTONS) {
      await page.getByRole('button', { name, exact: true }).click({ timeout: 30000 });
    }
    for (const [name] of BUTTONS) {
      let v = await env.waitFor(() => proof(`perspective-${name}`), `perspective-${name}`);
      if (name === 'GetCompletions') {
        // jedi is installed in the background after the gateway starts: ask again until it answers
        for (let i = 0; i < 40 && !/path/.test(v); i++) {
          await new Promise((r) => setTimeout(r, 3000));
          clear(`perspective-${name}`);
          await page.getByRole('button', { name, exact: true }).click();
          v = await env.waitFor(() => proof(`perspective-${name}`), `perspective-${name}`);
        }
      }
      EXPECT[name](v);
    }
  } finally { await browser.close(); }
});

test('callScript writes an audit event with the script path and outcome', async () => {
  const log = await env.waitFor(() => {
    const r = env.exec('cat /usr/local/bin/ignition/logs/python3-audit-*.log');
    return /callScript/.test(r.out) ? r.out : null;
  }, 'callScript audit lines');
  const lines = log.split('\n').filter((l) => l.includes('system.python3.callScript')).map((l) => JSON.parse(l));  // JSON Lines
  assert.ok(lines.some((e) => e.endpoint.includes('Fixture/add') && e.success === true), 'a successful call is recorded');
  assert.ok(lines.some((e) => e.endpoint.includes('Fixture/nope') && e.success === false && /not found/i.test(e.error || '')), 'a failed call is recorded with its error');
});
