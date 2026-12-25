// The remaining gateway-page controls (sidebar, Dashboard, IDE toolbar and output, Python Versions, Packages, Diagnostics, Logs,
// toast, error boundary, login prompt), one control per test, in a real browser at 1366x640. The evidence is what the control
// causes: a request the gateway answers, a state of the page that only the control can produce, a change on the gateway.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');

const NETWORK = !!process.env.PY3_RIG_PROXY || process.env.PY3_RIG_NETWORK === '1';
const needNet = { skip: NETWORK ? false : 'needs outbound network (set PY3_RIG_PROXY, or PY3_RIG_NETWORK=1 when containers have internet)' };
let browser; let page; let hdrs;
// A session token lasts a few minutes and the page tests are longer: take a new one when the old is four minutes old. The module
// refuses more than 100 requests a minute from one caller, so polling here is every 3 seconds, not every half second.
let tokenAt = 0;
const call = async (m, p, b) => {
  if (Date.now() - tokenAt > 4 * 60 * 1000) {
    const s = await pageFetch(page, 'POST', AUTH, { client_id: 'web-pages-suite' });
    if (!s.json) throw new Error(`session request answered ${s.status}: ${s.text}`);
    hdrs = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
    tokenAt = Date.now();
  }
  return pageFetch(page, m, API + p, b, hdrs);
};
const until = async (fn, what, seconds = 60) => {
  for (let i = 0; i < seconds / 3; i++) { const v = await fn(); if (v) return v; await new Promise((r) => setTimeout(r, 3000)); }
  throw new Error(`timed out waiting for ${what}`);
};

test.before(async () => {
  browser = await chromium.launch();
  ({ page } = await login(browser, env.url, env.password));
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'web-pages-suite' });
  hdrs = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
});
test.after(async () => { await browser.close(); });

const home = async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByRole('button', { name: 'Dashboard', exact: true }).waitFor({ timeout: 30000 });
};
const nav = async (label) => { await home(); await page.getByRole('button', { name: label, exact: true }).click(); };
const answered = (re, method = 'GET') => page.waitForResponse((r) => re.test(r.url()) && r.request().method() === method && r.status() === 200, { timeout: 30000 });

test('Sidebar: collapse and expand (button and Ctrl+B)', async () => {
  await home();
  await page.getByRole('button', { name: 'Collapse sidebar' }).click();
  await page.getByRole('button', { name: 'Expand sidebar' }).waitFor();
  await page.getByRole('button', { name: 'Expand sidebar' }).click();
  await page.getByRole('button', { name: 'Collapse sidebar' }).waitFor();
  await page.keyboard.press('Control+b');
  await page.getByRole('button', { name: 'Expand sidebar' }).waitFor();
  await page.keyboard.press('Control+b');
  await page.getByRole('button', { name: 'Collapse sidebar' }).waitFor();
});

test('Dashboard: Refresh asks the gateway again; New Script opens the IDE; Manage Packages opens Packages', async () => {
  await home();
  const [r] = await Promise.all([answered(/\/api\/v1\/health/), page.getByRole('button', { name: 'Refresh dashboard' }).click()]);
  assert.equal((await r.json()).success !== false, true);
  await page.getByRole('button', { name: 'New Script' }).click();
  await page.locator('.cm-content').first().waitFor({ timeout: 30000 });
  await home();
  await page.getByRole('button', { name: 'Manage Packages' }).click();
  await page.locator('.package-card').first().waitFor({ timeout: 30000 });
});

test('IDE: the Python version list shows the installed Python, and Run uses the chosen one', async () => {
  await nav('IDE');
  const sel = page.getByLabel('Select Python version');
  await sel.waitFor({ timeout: 30000 });
  const opts = await sel.locator('option').allInnerTexts();
  assert.ok(opts.length >= 1 && opts.every((o) => /3\.\d+/.test(o) || /default/i.test(o)), JSON.stringify(opts));
  await sel.selectOption({ index: opts.length - 1 });
  await page.locator('.cm-content').click();
  await page.keyboard.press('Control+A');
  await page.keyboard.insertText('import sys\nresult = "%d.%d" % sys.version_info[:2]');
  const [r] = await Promise.all([page.waitForResponse((x) => /\/exec$/.test(x.url())), page.getByRole('button', { name: 'Run script' }).click()]);
  const sent = JSON.parse(r.request().postData());
  const chosen = (await sel.inputValue());
  assert.equal(sent.version || '', chosen === 'default' ? '' : chosen, 'the request names the Python that was chosen');
  assert.match((await r.json()).result, /^3\.\d+$/);
});

test('IDE: the split toggle flips the layout; Output and Errors tabs show their own text; Clear output empties it', async () => {
  await nav('IDE');
  const toggle = page.getByRole('button', { name: 'Toggle split orientation' });
  const before = await toggle.getAttribute('title');
  await toggle.click();
  assert.notEqual(await toggle.getAttribute('title'), before);
  await toggle.click();
  assert.equal(await toggle.getAttribute('title'), before);
  const run = async (code) => {
    await page.locator('.cm-content').click();
    await page.keyboard.press('Control+A');
    await page.keyboard.insertText(code);
    await Promise.all([page.waitForResponse((x) => /\/exec$/.test(x.url())), page.getByRole('button', { name: 'Run script' }).click()]);
  };
  await run('print("visible on the Output tab")');
  await page.locator('.ide-output-area').getByText('visible on the Output tab').waitFor({ timeout: 30000 });
  await run('raise ValueError("visible on the Errors tab")');
  await page.locator('.ide-output-area').getByRole('button', { name: /Errors/ }).click();
  await page.locator('.ide-output-area').getByText(/visible on the Errors tab/).waitFor();
  await page.locator('.ide-output-area').getByRole('button', { name: /^Output/ }).click();
  await page.getByRole('button', { name: 'Clear output' }).click();
  await page.waitForFunction(() => !document.querySelector('.ide-output-area').innerText.includes('visible on the Errors tab'));
});

test('Python Versions: Refresh asks the gateway for the versions again', async () => {
  await nav('Python Versions');
  await page.locator('.version-card').first().waitFor({ timeout: 30000 });
  const [r] = await Promise.all([answered(/\/api\/v1\/versions/), page.locator('.versions-refresh-btn').click()]);
  assert.ok(Array.isArray((await r.json()).versions || (await r.json()).data?.versions || []));
});

test('Packages: Refresh, Verify all, the filter, and the Installed / Search tabs', async () => {
  await nav('Packages');
  await page.locator('.package-card').first().waitFor({ timeout: 30000 });
  await Promise.all([answered(/\/api\/v1\/packages/), page.locator('button[title="Refresh packages"]').click()]);
  const [v] = await Promise.all([answered(/\/api\/v1\/packages\/verify/, 'POST'), page.locator('button[title="Verify all installed packages"]').click()]);
  assert.ok(v.ok());
  const total = await page.locator('.package-card').count();
  await page.getByPlaceholder('Search installed packages…').fill('jedi');
  await page.waitForFunction((n) => document.querySelectorAll('.package-card').length < n, total);
  assert.ok(await page.locator('.package-card__name', { hasText: /jedi/i }).count() >= 1);
  await page.getByPlaceholder('Search installed packages…').fill('');
  await page.waitForFunction((n) => document.querySelectorAll('.package-card').length === n, total);
  await page.getByRole('button', { name: /Search PyPI/ }).click();
  await page.getByPlaceholder('Search PyPI packages...').waitFor();
  await page.getByRole('button', { name: /Installed/ }).first().click();
  await page.locator('.package-card').first().waitFor();
});

test('Packages: the Install package dialog opens, takes a name, and Cancel closes it without installing', async () => {
  await nav('Packages');
  await page.locator('button[title="Install a package from PyPI"]').click();
  const dlg = page.getByRole('dialog');
  await dlg.getByPlaceholder('e.g. requests').fill('six');
  await dlg.getByRole('button', { name: 'Cancel' }).click();
  await dlg.waitFor({ state: 'detached' });
  const status = await call('GET', '/packages/status');
  assert.ok(!/"six"/.test(status.text), 'nothing was installed');
});

test('Packages: Install package from PyPI by name with a version constraint, then Uninstall', needNet, async () => {
  await nav('Packages');
  await page.locator('button[title="Install a package from PyPI"]').click();
  const dlg = page.getByRole('dialog');
  await dlg.getByPlaceholder('e.g. requests').fill('six');
  await dlg.getByPlaceholder('e.g. >=1.0.0 or ==2.28.0').fill('>=1.16');
  const [inst] = await Promise.all([page.waitForResponse((x) => /\/packages\/install\//.test(x.url()), { timeout: 180000 }), dlg.getByRole('button', { name: /^Install/ }).last().click()]);
  assert.match(decodeURIComponent(inst.url()), /six>=1\.16$/, `the constraint went to the gateway: ${decodeURIComponent(inst.url())}`);
  assert.equal((await inst.json()).success, true, await inst.text());
  await until(async () => (await call('POST', '/exec', { code: 'import six\nresult = six.__version__' })).json.result, 'six importable by the gateway Python', 120);
  await call('POST', '/packages/uninstall/six', {});
});

test('Packages: a PyPI search result expands, lets a version be picked, and Install installs exactly that version', needNet, async () => {
  await nav('Packages');
  await page.getByRole('button', { name: /Search PyPI/ }).click();
  await page.getByPlaceholder('Search PyPI packages...').fill('six');
  await page.getByRole('button', { name: /^six \S+, collapsed$/ }).first().click({ timeout: 90000 });
  await page.getByRole('button', { name: /^six \S+, expanded$/ }).waitFor();
  const pick = page.locator('.pypi-search__version-select').first();
  await pick.waitFor({ timeout: 60000 });
  await pick.selectOption('1.16.0');
  const [inst] = await Promise.all([page.waitForResponse((x) => /\/packages\/install\//.test(x.url()), { timeout: 180000 }), page.locator('button[title="Install six==1.16.0"]').click()]);
  assert.match(decodeURIComponent(inst.url()), /install\/six==1\.16\.0$/);
  assert.equal((await inst.json()).success, true);
  await until(async () => (await call('POST', '/exec', { code: 'import six\nresult = six.__version__' })).json.result === '1.16.0', 'six 1.16.0 on the gateway', 120);
  await call('POST', '/packages/uninstall/six', {});
});

test('Diagnostics: Refresh, the raw data popup opens and closes, the level pills, pause, auto-scroll', async () => {
  await nav('Diagnostics');
  await page.getByRole('log', { name: 'Module log' }).waitFor({ timeout: 30000 });
  await Promise.all([answered(/\/api\/v1\/diagnostics/), page.locator('button[title="Refresh diagnostics"]').click()]);
  await page.getByRole('button', { name: /Raw Diagnostics/ }).click();
  const raw = page.getByRole('dialog', { name: 'Raw Diagnostics' });
  assert.match(await raw.locator('.diag-raw-json').innerText(), /poolStats/);
  await raw.getByRole('button', { name: 'Close' }).click();
  assert.equal(await page.getByRole('dialog').count(), 0);
  await page.getByRole('button', { name: /Raw Diagnostics/ }).click();
  await page.getByRole('dialog', { name: 'Raw Diagnostics' }).waitFor();
  await page.keyboard.press('Escape');
  assert.equal(await page.getByRole('dialog').count(), 0);
  const [r] = await Promise.all([page.waitForResponse((x) => /\/api\/v1\/logs/.test(x.url()) && /level=ERROR/.test(x.url())), page.getByRole('button', { name: 'ERROR', exact: true }).click()]);
  assert.ok(r.ok());
  await page.getByRole('button', { name: 'ALL', exact: true }).click();
  await page.locator('[title="Pause live logs"]').click();
  await page.locator('[title="Resume live logs"]').waitFor();
  await page.getByText('Paused').waitFor();
  await page.locator('[title="Resume live logs"]').click();
  await page.locator('[title="Auto-scroll enabled"]').click();
  await page.locator('[title="Auto-scroll disabled"]').click();
});

test('Diagnostics: editing the pool size resizes the pool on the gateway', async () => {
  await nav('Diagnostics');
  await page.getByRole('button', { name: /^Pool size \d+, click to change$/ }).click({ timeout: 30000 });
  await page.locator('.pool-size-input').fill('2');
  await page.keyboard.press('Enter');
  await until(async () => (await call('GET', '/pool-stats')).json.poolSize === 2, 'pool size 2 on the gateway');
  await page.getByRole('button', { name: 'Pool size 2, click to change' }).waitFor({ timeout: 30000 });
  assert.equal((await call('POST', '/pool-size', { size: 3 })).json.success, true);
});

test('Logs view: level, filter, pause, auto-scroll, Refresh, Load more', async () => {
  await nav('Logs');
  await page.locator('.logs-entry').first().waitFor({ timeout: 30000 });
  const [r] = await Promise.all([page.waitForResponse((x) => /\/api\/v1\/logs/.test(x.url()) && /level=ERROR/.test(x.url())), page.locator('.logs-level-select').selectOption('ERROR')]);
  assert.ok(r.ok());
  await page.locator('.logs-level-select').selectOption('ALL');
  await page.locator('.logs-entry').first().waitFor();
  const all = await page.locator('.logs-entry').count();
  await page.getByPlaceholder('Filter logs...').fill('zzz-no-such-text-zzz');
  await page.waitForFunction(() => document.querySelectorAll('.logs-entry').length === 0);
  await page.getByPlaceholder('Filter logs...').fill('');
  await page.waitForFunction((n) => document.querySelectorAll('.logs-entry').length >= 1 && n > 0, all);
  await page.locator('.logs-pause-btn').click();
  await page.locator('[title="Resume live logs"]').waitFor();
  await page.locator('.logs-pause-btn').click();
  await page.locator('.logs-autoscroll-btn').click();
  await page.locator('[title="Auto-scroll disabled"]').waitFor();
  await page.locator('.logs-autoscroll-btn').click();
  await Promise.all([answered(/\/api\/v1\/logs/), page.locator('.logs-refresh-btn').click()]);
  // Load more: the page asks for 100 lines and shows the button when the gateway says there are more (review 8, N27: the
  // button was clicked only if it happened to be there). The gateway is given more than 100 log lines first (each session
  // request logs lines), then the button must be there, and a click must add the next, older rows below.
  for (let i = 0; i < 40; i++) {
    const r = await call('GET', '/logs?lines=101');
    if (r.json && (r.json.data || r.json).count >= 101) break;
    await pageFetch(page, 'POST', AUTH, { client_id: 'web-pages-logs' });
  }
  await page.locator('.logs-pause-btn').click();   // paused, so the 5 s auto-refresh does not put back the first 100 rows
  await page.locator('[title="Resume live logs"]').waitFor();
  await Promise.all([answered(/\/api\/v1\/logs/), page.locator('.logs-refresh-btn').click()]);
  const more = page.locator('.logs-load-more-btn');
  await more.waitFor({ timeout: 15000 });
  assert.equal(await page.locator('.logs-entry').count(), 100);
  const [r2] = await Promise.all([page.waitForResponse((x) => /\/api\/v1\/logs\?.*after=\d+/.test(x.url()) && x.status() === 200, { timeout: 30000 }), more.click()]);
  const added = ((await r2.json()).data || (await r2.json())).entries.length;
  assert.ok(added > 0, 'the gateway sent older rows');
  await page.waitForFunction((n) => document.querySelectorAll('.logs-entry').length === n, 100 + added, { timeout: 10000 });
  await page.locator('.logs-pause-btn').click();
});

// The README picture of the Designer's log showed a two-line script as 'import statisticsstatistics.me...': the audit record
// held the raw line break, and a one-line log row drew it as nothing. The record now writes it as \n; every view shows that.
test('Audit log: a two-line script keeps its line break visible as \\n in GET /logs, the Logs view and the Diagnostics log', async () => {
  const marker = `audit${Date.now()}`;
  const code = `import statistics\nstatistics.mean([1, 2, 3])  # ${marker}`;
  const shown = `Details=import statistics\\nstatistics.mean([1, 2, 3])  # ${marker}`;
  const r = await call('POST', '/check-syntax', { code });
  assert.equal(r.status, 200, r.text);
  const entry = await until(async () => {
    const l = await call('GET', `/logs?lines=50&filter=${marker}`);
    return ((l.json.data || l.json).entries || []).find((e) => /PYTHON_CHECK_SYNTAX/.test(e.message));
  }, 'the audit record in GET /logs');
  assert.ok(entry.message.includes(shown), `GET /logs message ${JSON.stringify(entry.message)} holds ${JSON.stringify(shown)}`);
  assert.ok(!/[\r\n]/.test(entry.message), `one line: ${JSON.stringify(entry.message)}`);
  // the Logs view, filtered to this record
  await nav('Logs');
  await page.getByPlaceholder('Filter logs...').fill(marker);
  const row = page.locator('.logs-entry__message', { hasText: marker }).first();
  await row.waitFor({ timeout: 30000 });
  assert.ok((await row.innerText()).includes(shown), `Logs view shows ${JSON.stringify(await row.innerText())}`);
  // the Diagnostics page's module log
  await nav('Diagnostics');
  const diag = page.locator('.diag-logs-entry__msg', { hasText: marker }).first();
  await diag.waitFor({ timeout: 30000 });
  assert.ok((await diag.innerText()).includes(shown), `Diagnostics log shows ${JSON.stringify(await diag.innerText())}`);
});

test('Toast: a failure toast appears and its close button removes it', async () => {
  await nav('Scripts');
  await page.locator('.script-tree-item').first().waitFor({ timeout: 30000 }).catch(() => {});
  // a refused New Script (a name the gateway rejects) raises an error toast
  page.once('dialog', (d) => d.accept('CON'));
  await page.getByRole('button', { name: 'New Script' }).click();
  const toast = page.locator('.toast', { hasText: /Failed to create script/ });
  await toast.waitFor({ timeout: 30000 });
  await toast.getByRole('button', { name: 'Close' }).click();
  await toast.waitFor({ state: 'detached' });
});

test('Login prompt: when the gateway rejects the session the page asks to log in, with a link to the gateway login', async () => {
  const ctx = await browser.newContext({ storageState: await page.context().storageState() });
  const p = await ctx.newPage();
  await p.route('**/api/v1/health', (route) => route.fulfill({ status: 401, contentType: 'application/json', body: '{"error":"Unauthorized"}' }));
  await p.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await p.getByRole('heading', { name: 'Authentication Required' }).waitFor({ timeout: 30000 });
  assert.equal(await p.getByRole('link', { name: 'Log In to Gateway' }).getAttribute('href'), '/web/login');
  await ctx.close();
});

test('Error boundary: a view that cannot draw its data shows the recovery panel, and Reset brings the page back', async () => {
  const ctx = await browser.newContext({ storageState: await page.context().storageState() });
  const p = await ctx.newPage();
  let broken = true;
  await p.route('**/api/v1/scripts/list**', (route) => broken
    ? route.fulfill({ status: 200, contentType: 'application/json', body: '{"success":true,"scripts":[null]}' })
    : route.continue());
  await p.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await p.getByRole('button', { name: 'Scripts', exact: true }).click({ timeout: 30000 });
  const reset = p.locator('.error-boundary-btn');
  await reset.waitFor({ timeout: 30000 });
  broken = false;
  await reset.click();
  await p.getByRole('button', { name: 'Scripts', exact: true }).click();
  await ctx.close();
});
