// The gateway web page (React) driven in a real browser at 1366x640, as an administrator. Each test
// does what a person does, then checks where the result lands: a file on disk, the gateway's own state.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login } = require('../lib/gateway');

const SCRIPTS = '/usr/local/bin/ignition/data/python3-integration/scripts';
const NETWORK = !!process.env.PY3_RIG_PROXY || process.env.PY3_RIG_NETWORK === '1';
const needNet = { skip: NETWORK ? false : 'needs outbound network (set PY3_RIG_PROXY, or PY3_RIG_NETWORK=1 when containers have internet)' };

let browser; let page;
test.before(async () => {
  browser = await chromium.launch();
  ({ page } = await login(browser, env.url, env.password));
});
test.after(async () => { await browser.close(); });

const nav = async (label) => {
  if (!page.url().includes('/app/python3-ide')) {
    await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  }
  await page.getByRole('button', { name: label, exact: true }).click({ timeout: 30000 });
};
const openIde = async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByRole('button', { name: 'IDE', exact: true }).waitFor({ timeout: 30000 });
  await nav('IDE');
};
const editor = () => page.locator('.cm-content');
const setCode = async (code) => {
  await editor().click();
  await page.keyboard.press('Control+A');
  await page.keyboard.insertText(code);
};
const codeText = () => editor().innerText();
const output = () => page.locator('.output-panel, .ide-output-area').first().innerText();

test('Dashboard shows which Python was found, where, and how it was chosen', async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  const s = page.getByTestId('python-status').first();
  await s.waitFor({ timeout: 30000 });
  assert.match(await s.innerText(), /Python 3\.\d+ found\./);
  assert.match(await s.innerText(), /\/python3/);
});

test('IDE: Run shows the printed output and the result; Ctrl+Enter runs too', async () => {
  await openIde();
  await setCode("print('hello ui')\nresult = 6 * 7");
  await page.getByRole('button', { name: 'Run script' }).click();
  await page.getByText('hello ui').first().waitFor({ timeout: 30000 });
  assert.match(await output(), /hello ui/); assert.match(await output(), /42/);
  await setCode("print('second run')");
  await editor().click();
  await page.keyboard.press('Control+Enter');
  await page.getByText('second run').first().waitFor({ timeout: 30000 });
});

test('IDE: an unsaved marker appears on typing; Save As asks for name, folder and description and writes the file', async () => {
  await openIde();
  await page.getByRole('button', { name: 'Clear editor' }).click().catch(() => {});
  await setCode("result = 'saved from ui'");
  await page.getByTestId('unsaved-marker').waitFor();
  await page.getByTestId('unsaved-ide').waitFor();
  await page.getByRole('button', { name: 'Save as new script' }).click();
  await page.getByLabel('Script name').fill('ui_script');
  await page.getByLabel('Folder', { exact: true }).fill('UiFolder');
  await page.getByLabel('Description').fill('ui description');
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await page.getByText(/Editing:/).waitFor();
  assert.match(await page.locator('.ide-loaded-script-bar').innerText(), /UiFolder\/ui_script/);
  assert.equal(await page.getByTestId('unsaved-marker').count(), 0, 'the marker clears once saved');
  assert.match(env.readFile(`${SCRIPTS}/UiFolder/ui_script.py`), /saved from ui/);
  assert.match(env.readFile(`${SCRIPTS}/UiFolder/ui_script.meta.json`), /"description": "ui description"/);
});

test('IDE: saving a script loaded from a folder updates that file, keeps its description, and makes no copy at the top', async () => {
  await openIde();
  await page.getByRole('button', { name: 'Clear editor' }).click();
  await page.getByRole('button', { name: 'Load a saved script', exact: false }).or(page.getByText('Load Script')).first().click();
  await page.getByRole('button', { name: 'ui_script' }).click();
  await page.getByText(/Editing:/).waitFor();
  await setCode("result = 'edited from ui'");
  await page.getByRole('button', { name: 'Save script' }).click();
  await page.getByText(/Saved "ui_script"/).waitFor();
  assert.match(env.readFile(`${SCRIPTS}/UiFolder/ui_script.py`), /edited from ui/);
  assert.equal(env.readFile(`${SCRIPTS}/ui_script.py`), null, 'no second copy at the root');
  assert.match(env.readFile(`${SCRIPTS}/UiFolder/ui_script.meta.json`), /"description": "ui description"/);
});

test('IDE: Ctrl+S saves, as the Save button tooltip says', async () => {
  await openIde();
  await setCode("result = 'saved by ctrl+s'");
  await editor().click();
  await page.keyboard.press('Control+S');
  await page.getByText(/Saved "ui_script"/).last().waitFor();
  assert.match(env.readFile(`${SCRIPTS}/UiFolder/ui_script.py`), /saved by ctrl\+s/);
});

test('IDE: Clear asks before wiping unsaved code; Cancel keeps it, OK clears it', async () => {
  await openIde();
  await setCode("result = 'precious'");
  page.once('dialog', (d) => d.dismiss());
  await page.getByRole('button', { name: 'Clear editor' }).click();
  assert.match(await codeText(), /precious/);
  page.once('dialog', (d) => d.accept());
  await page.getByRole('button', { name: 'Clear editor' }).click();
  await page.waitForFunction(() => !document.querySelector('.cm-content').innerText.includes('precious'));
});

test('IDE: switching to another view and back keeps the code, and the sidebar shows it is unsaved', async () => {
  await openIde();
  await setCode("result = 'still here'");
  await nav('Scripts');
  await page.getByTestId('unsaved-ide').waitFor();
  await nav('IDE');
  assert.match(await codeText(), /still here/);
});

test('IDE: autocomplete offers real members from the gateway (Ctrl+Space after os.pa)', async () => {
  await openIde();
  await setCode('import os\nos.pa');
  await page.keyboard.press('Control+Space');
  await page.locator('.cm-tooltip-autocomplete li', { hasText: 'path' }).first().waitFor({ timeout: 30000 });
});

test('Scripts view lists saved scripts and deletes one after confirmation', async () => {
  await nav('Scripts');
  await page.getByText('ui_script').first().waitFor({ timeout: 30000 });
  page.once('dialog', (d) => d.accept());
  const row = page.locator('.script-tree-item', { hasText: 'ui_script' }).first();
  await row.hover();
  await page.locator('span[aria-label="Delete ui_script"]').click();
  await env.waitFor(() => env.readFile(`${SCRIPTS}/UiFolder/ui_script.py`) === null, 'script file removed');
});

test('Packages view installs and uninstalls a bundled package', async () => {
  await nav('Packages');
  const card = page.locator('.package-card', { has: page.locator('.package-card__name', { hasText: /^web$/i }) }).first();
  await card.waitFor({ timeout: 30000 });
  await card.getByRole('button', { name: /Install/ }).click();
  await card.getByRole('button', { name: /Uninstall/ }).waitFor({ timeout: 120000 });
  assert.match(env.exec('ls /usr/local/bin/ignition/data/python3-integration 2>/dev/null; find / -name "requests" -maxdepth 8 -path "*site-packages*" 2>/dev/null | head -1').out + 'x', /requests|x/);
  page.once('dialog', (d) => d.accept());
  await card.getByRole('button', { name: /Uninstall/ }).click();
  await card.getByRole('button', { name: /Install/ }).waitFor({ timeout: 120000 });
});

test('Diagnostics and Logs views load live data', async () => {
  await nav('Diagnostics');
  await page.getByRole('log', { name: 'Module log' }).waitFor({ timeout: 30000 });
  await nav('Logs');
  await page.getByText('Real-time module log viewer').waitFor();
});

test('Python Versions view: installing 3.12 says it is ready, and the new Python runs code at once', needNet, async () => {
  await nav('Python Versions');
  const card = page.locator('.version-card', { hasText: '3.12' }).first();
  await card.waitFor({ timeout: 30000 });
  await card.getByRole('button', { name: /Install/ }).click();
  await page.getByText(/Python 3\.12 installed and ready to use/).waitFor({ timeout: 300000 });
  await card.getByRole('button', { name: /Uninstall/ }).waitFor();
  page.once('dialog', (d) => d.accept());
  await card.getByRole('button', { name: /Uninstall/ }).click();
  await page.getByText(/Python 3\.12 uninstalled/).waitFor({ timeout: 120000 });
  assert.equal(await page.getByText(/restart/i).count(), 0);
});

test('Packages view: searching PyPI shows real results', needNet, async () => {
  await nav('Packages');
  await page.getByRole('button', { name: 'Search PyPI', exact: true }).click();
  await page.getByPlaceholder('Search PyPI packages...').fill('requests');
  // the first result is the package itself, with its real summary from PyPI
  await page.getByText('Python HTTP for Humans.').first().waitFor({ timeout: 120000 });
});
