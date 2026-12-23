// Runs on a gateway with NO Python configured (the module downloads its own at first start), because a configured
// -Dignition.python3.path wins over everything and would hide the case that matters. Needs the network and fails without it.
// What survives a restart: an installed Python comes back with its pool, and the default stays the
// interpreter the administrator configured (it used to become whichever version had been installed).
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');


test('after a restart the Python the module downloaded at first start is still the default, an installed 3.12 has its pool, and earlier packages are still there', async () => {
  let browser = await chromium.launch();
  try {
    let { page } = await login(browser, env.url, env.password);
    let s = await pageFetch(page, 'POST', AUTH, { client_id: 'restart' });
    let h = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
    let r = await pageFetch(page, 'POST', API + '/packages/install/web', {}, h);
    assert.equal(r.json.success, true, r.text);
    r = await pageFetch(page, 'POST', API + '/distributions/install', { version: '3.12' }, h);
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
    r = await pageFetch(page, 'POST', API + '/exec', { code: 'import requests\nresult = 1', version: '3.11' }, h);
    assert.equal(r.json.success, true, 'the packages installed before the restart are still importable on 3.11: ' + r.text);
    r = await pageFetch(page, 'POST', API + '/exec', { code: 'import sys\nresult = sys.version_info.minor', version: '3.12' }, h);
    assert.match(r.json.result, /^12/, r.text);
    r = await pageFetch(page, 'POST', API + '/distributions/uninstall', { version: '3.12' }, h);
    assert.equal(r.json.success, true, r.text);
  } finally { await browser.close(); }
});
