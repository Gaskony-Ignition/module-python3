// First hour on a gateway with no Python and no route to the internet: the module must say so, why,
// and what to do, in the UI and in the status route, instead of showing "Running" with a dead pool.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');

let browser; let page; let hdrs;
test.before(async () => {
  browser = await chromium.launch();
  ({ page } = await login(browser, env.url, env.password));
  hdrs = {};
});
test.after(async () => { await browser.close(); });

test('GET /status says no Python was found, why, and how to fix it', async () => {
  const r = await env.waitFor(async () => {
    const x = await pageFetch(page, 'GET', API + '/status', undefined, hdrs);
    return x.json && x.json.state === 'failed' ? x : null;
  }, 'status to report the failure', 180);
  assert.equal(r.json.pythonFound, false);
  assert.match(r.json.reason, /could not download|cannot reach github\.com/i);
  assert.ok(r.json.fix.some((f) => /ignition\.python3\.path/.test(f)), r.text);
  assert.ok(r.json.fix.some((f) => /github\.com/.test(f)), r.text);
});

test('the web UI shows the same answer on the Dashboard instead of a silent empty pool', async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  const status = page.getByTestId('python-status').first();
  await status.waitFor({ timeout: 30000 });
  const text = await status.innerText();
  assert.match(text, /No Python is running/);
  assert.match(text, /github\.com/);
  assert.match(text, /ignition\.python3\.path/);
});

// The rig names roles the admin user does not hold, so the admin reaches the page but is refused a token.
test('a signed-in user who is refused a token is told which roles are needed, in a banner', async () => {
  const r = await pageFetch(page, 'POST', AUTH, { client_id: 'offline' });
  assert.equal(r.status, 403, r.text);
  const banner = page.getByTestId('role-banner');
  await banner.waitFor({ timeout: 30000 });
  assert.match(await banner.innerText(), /none of the Ignition roles needed to use Python 3 \(Nobody\)/);
});
