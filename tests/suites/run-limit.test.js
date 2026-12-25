// GAS-583: the run limit (100 runs a minute) is counted per signed-in user, not per remote address, and a refusal is an
// HTTP 429 with a Retry-After header. Every call here comes from the rig's one host, as calls from users behind one reverse
// proxy do, so two users sharing an address must not share a count. Also: the gateway web page asks for its session token
// once when it opens, however many of its views want a token at the same moment.
const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');
const { ensureRole, createUser } = require('../lib/users');

const pw = () => 'Tq9!' + crypto.randomBytes(9).toString('base64url');
const FIRST = { name: 'limituser1', pw: pw() };
const SECOND = { name: 'limituser2', pw: pw() };
let browser;

// A signed-in page for the user and that page's session token headers.
async function signIn(user) {
  const { page } = await login(browser, env.url, user.pw, user.name);
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'run-limit-suite' });
  assert.equal(s.status, 200, s.text);
  return { page, hdrs: { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token } };
}

// n POST /exec calls from inside the page, one after another; each call's status, Retry-After and body.
function runs(u, n) {
  return u.page.evaluate(async (a) => {
    const out = [];
    for (let i = 0; i < a.n; i++) {
      const r = await fetch(a.url, {
        method: 'POST', credentials: 'include',
        headers: Object.assign({ 'Content-Type': 'application/json' }, a.hdrs),
        body: JSON.stringify({ code: 'result = 1' }),
      });
      out.push({ status: r.status, retryAfter: r.headers.get('Retry-After'), text: (await r.text()).slice(0, 300) });
    }
    return out;
  }, { url: API + '/exec', hdrs: u.hdrs, n });
}

test.before(async () => {
  browser = await chromium.launch();
  const { page } = await login(browser, env.url, env.password);
  await ensureRole(page, env.url, 'Py3Author');   // the rig names -Dignition.python3.roles.author=Py3Author
  await createUser(page, env.url, FIRST.name, FIRST.pw, ['Py3Author']);
  await createUser(page, env.url, SECOND.name, SECOND.pw, ['Py3Author']);
});
test.after(async () => { await browser.close(); });

test('the 101st run in a minute is refused with 429 and Retry-After; another user at the same address still runs', async () => {
  const first = await signIn(FIRST);
  const second = await signIn(SECOND);
  const got = await runs(first, 101);
  const early = got.slice(0, 100).filter((r) => r.status !== 200);
  assert.deepEqual(early, [], 'the first 100 runs all answer 200');
  const last = got[100];
  assert.equal(last.status, 429, `the 101st run: ${last.status} ${last.text}`);
  assert.match(last.retryAfter || '', /^[0-9]+$/, `Retry-After: ${last.retryAfter}`);
  const secs = Number(last.retryAfter);
  assert.ok(secs >= 1 && secs <= 60, `Retry-After ${secs} is within the minute`);
  assert.match(JSON.parse(last.text).error, /100 runs a minute per user/);
  // the second user comes from the same address (this host) in the same minute
  const other = await runs(second, 1);
  assert.equal(other[0].status, 200, `the second user's run: ${other[0].status} ${other[0].text}`);
});

test('the web page asks for one session token when it opens', async () => {
  const { page } = await login(browser, env.url, env.password);
  const sessions = [];
  page.on('request', (r) => { if (r.method() === 'POST' && r.url().includes('/data/python3integration/auth/session')) sessions.push(r.url()); });
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.waitForLoadState('networkidle');
  await page.waitForTimeout(3000);
  assert.equal(sessions.length, 1, `session requests while the page opened: ${sessions.length}`);
});
