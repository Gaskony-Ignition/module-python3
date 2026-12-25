// An execution that runs past ignition.python3.exec.timeout.seconds (this gateway: 8) is stopped with a message, and the pool recovers.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');

test('a run longer than the execution timeout is stopped, says so, and the next run works', async () => {
  const browser = await chromium.launch();
  try {
    const { page } = await login(browser, env.url, env.password);
    const s = await pageFetch(page, 'POST', AUTH, { client_id: 'timeout' });
    const h = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
    const t0 = Date.now();
    let r = await pageFetch(page, 'POST', API + '/exec', { code: 'import time\ntime.sleep(60)\nresult = "finished"' }, h);
    const took = Date.now() - t0;
    assert.equal(r.json.success, false, r.text);
    assert.match(r.text, /ran longer than 8 s and was stopped/, r.text);
    assert.ok(took < 30000, `stopped near the timeout, not after the sleep: ${took} ms`);
    r = await env.waitFor(async () => { const x = await pageFetch(page, 'POST', API + '/exec', { code: 'result = 6 * 7' }, h); return x.json && x.json.success ? x : null; }, 'the pool to run code again', 60);
    assert.equal(r.json.result, '42');   // a Python int, not 42.0
  } finally { await browser.close(); }
});
