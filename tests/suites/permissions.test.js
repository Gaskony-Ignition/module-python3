// Role checks on the routes that change something, with real gateway users who hold different roles.
// The rig names -Dignition.python3.roles.author=Py3Author, so this also proves the module works on a
// gateway whose roles are not called Administrator or Designer.
const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');
const { createRole, createUser } = require('../lib/users');

const pw = () => 'Tq9!' + crypto.randomBytes(9).toString('base64url');
const PLAIN = { name: 'plainuser', pw: pw() };
const AUTHOR = { name: 'authoruser', pw: pw() };
let browser;
const sessions = {};

async function as(user) {
  if (!sessions[user.name]) {
    const { ctx, page } = await login(browser, env.url, user.pw, user.name);
    sessions[user.name] = page;
  }
  const page = sessions[user.name];
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'perm-suite' });
  const hdrs = s.json && s.json.token ? { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token } : { 'X-CSRF-Token': 'none' };
  return { page, session: s, call: (m, p, b) => pageFetch(page, m, API + p, b, hdrs) };
}

test.before(async () => {
  browser = await chromium.launch();
  const { page } = await login(browser, env.url, env.password);
  await createRole(page, env.url, 'Py3Author');
  await createUser(page, env.url, PLAIN.name, PLAIN.pw, []);
  await createUser(page, env.url, AUTHOR.name, AUTHOR.pw, ['Py3Author']);
});
test.after(async () => { await browser.close(); });

test('a signed-in user with no matching role gets a 403 naming the roles, and no token', async () => {
  const u = await as(PLAIN);
  assert.equal(u.session.status, 403, u.session.text);
  assert.match(u.session.json.error, /none of the Ignition roles needed to use Python 3 \(Py3Author, Administrator\)/);
  assert.match(u.session.json.error, /ignition\.python3\.roles\.author/);
  assert.equal(u.session.json.api_token, undefined);
});

test('that user cannot save, delete, call a script or resize the pool, even from their own session', async () => {
  const u = await as(PLAIN);
  const cases = [
    ['POST', '/scripts/save', { name: 'perm_plain', code: 'result = 1' }, /save scripts/],
    ['POST', '/scripts/delete/perm_plain', {}, /delete scripts/],
    ['POST', '/call-script', { scriptPath: 'Fixture/add', args: [1, 2] }, /run saved scripts/],
    ['POST', '/pool-size', { size: 2 }, /change the pool size/],
    ['POST', '/check-syntax', { code: 'x=1' }, /run Python/],
    ['POST', '/completions', { code: 'import os\nos.', line: 2, column: 3 }, /run Python/],
    ['GET', '/example', undefined, /run Python/],
    ['GET', '/packages/search-pypi?q=requests', undefined, /search PyPI/],
  ];
  for (const [m, p, b, msg] of cases) {
    const r = await u.call(m, p, b);
    assert.equal(r.status, 403, `${p} -> ${r.status} ${r.text}`);
    assert.match(r.json.error, msg);
  }
  const files = env.exec('ls /usr/local/bin/ignition/data/python3-integration/scripts').out;
  assert.ok(!files.includes('perm_plain'), 'nothing was written');
  const pool = await (await as(PLAIN)).call('GET', '/pool-stats');
  assert.notEqual(pool.json && pool.json.poolSize, 2, 'the pool size did not change');
});

test('a user holding the configured custom role can author but not resize the pool', async () => {
  const u = await as(AUTHOR);
  assert.equal(u.session.status, 200, u.session.text);
  assert.equal(u.session.json.security_mode, 'DESIGNER_ADMIN');
  let r = await u.call('POST', '/scripts/save', { name: 'perm_author', code: 'result = args[0] + 1', folderPath: 'Perm' });
  assert.equal(r.json.success, true, r.text);
  assert.match(env.readFile('/usr/local/bin/ignition/data/python3-integration/scripts/Perm/perm_author.py'), /args\[0\]/);
  r = await u.call('POST', '/call-script', { scriptPath: 'Perm/perm_author', args: [41] });
  assert.match(r.json.result, /^42/, r.text);
  r = await u.call('POST', '/pool-size', { size: 2 });
  assert.equal(r.status, 403, r.text); assert.match(r.json.error, /Administrator/);
  r = await u.call('POST', '/scripts/delete/perm_author', {});
  assert.equal(r.json.success, true, r.text);
  assert.ok(!env.exec('ls /usr/local/bin/ignition/data/python3-integration/scripts/Perm').out.includes('perm_author'));
});

// A user with none of the module's roles cannot even open the module's page: the gateway answers "Page
// Not Found" before any module code runs. The banner for a user who does reach the page but is refused a
// token is checked in suites-offline/offline-status.test.js, where the rig names roles the admin lacks.
test('a user with no role is not offered the module page at all', async () => {
  const page = sessions[PLAIN.name];
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByText('Page Not Found').waitFor({ timeout: 30000 });
});
