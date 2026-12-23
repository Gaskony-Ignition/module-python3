// What survives a restart: an installed Python comes back with its pool, and the default stays the
// interpreter the administrator configured (it used to become whichever version had been installed).
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');

const NETWORK = !!process.env.PY3_RIG_PROXY || process.env.PY3_RIG_NETWORK === '1';

test('after a restart an installed 3.12 has its pool and 3.11 is still the default', { skip: NETWORK ? false : 'needs outbound network' }, async () => {
  let browser = await chromium.launch();
  try {
    let { page } = await login(browser, env.url, env.password);
    let s = await pageFetch(page, 'POST', AUTH, { client_id: 'restart' });
    let h = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
    let r = await pageFetch(page, 'POST', API + '/distributions/install', { version: '3.12' }, h);
    assert.equal(r.json.success, true, r.text);
    await browser.close();

    await env.restart();

    browser = await chromium.launch();
    ({ page } = await login(browser, env.url, env.password));
    s = await pageFetch(page, 'POST', AUTH, { client_id: 'restart' });
    h = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
    r = await env.waitFor(async () => { const v = await pageFetch(page, 'GET', API + '/versions', undefined, h); return v.json && v.json.versions && v.json.versions.length > 1 ? v : null; }, 'both versions after restart', 180);
    assert.deepEqual([...r.json.versions].sort(), ['3.11', '3.12']);
    assert.equal(r.json.default, '3.11');
    r = await pageFetch(page, 'POST', API + '/exec', { code: 'import sys\nresult = sys.version_info.minor', version: '3.12' }, h);
    assert.match(r.json.result, /^12/, r.text);
    r = await pageFetch(page, 'POST', API + '/distributions/uninstall', { version: '3.12' }, h);
    assert.equal(r.json.success, true, r.text);
  } finally { await browser.close(); }
});
