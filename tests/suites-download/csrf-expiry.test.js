// The CSRF token a web-page session holds is accepted for ignition.python3.csrf.expiry.seconds (this gateway: 8) and refused after;
// a new token works again. A browser-session request (cookie, no Bearer) is the case CSRF protects.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');

test('a session CSRF token is refused after its expiry, and a fresh one works', async () => {
  const browser = await chromium.launch();
  try {
    const { page } = await login(browser, env.url, env.password);
    const token = async () => (await pageFetch(page, 'POST', AUTH, { client_id: 'csrf' })).json.token;
    // state-changing, cookie session, CSRF header only: delete of a script that does not exist is harmless and answers 200 or 4xx
    // with a message; what matters is whether it was refused for the CSRF token
    const attempt = (t) => pageFetch(page, 'POST', API + '/scripts/delete/csrf_probe_none', {}, { 'X-CSRF-Token': t });
    const t1 = await token();
    let r = await attempt(t1);
    assert.doesNotMatch(r.text, /CSRF/, `a fresh token is accepted: ${r.text}`);
    await new Promise((res) => setTimeout(res, 11000));
    r = await attempt(t1);
    assert.match(r.text, /CSRF token validation failed/, `the expired token is refused: ${r.status} ${r.text}`);
    const t2 = await token();
    r = await attempt(t2);
    assert.doesNotMatch(r.text, /CSRF/, `a new token is accepted again: ${r.text}`);
  } finally { await browser.close(); }
});
