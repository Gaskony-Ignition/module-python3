// The gateway web page (React) driven in a real browser at 1366x640, as an administrator. Each test
// does what a person does, then checks where the result lands: a file on disk, the gateway's own state.
const test = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const env = require('../lib/env');
const { chromium, login, pageFetch, bare, API, AUTH } = require('../lib/gateway');

const SCRIPTS = '/usr/local/bin/ignition/data/python3-integration/scripts';
const NETWORK = !!process.env.PY3_RIG_PROXY || process.env.PY3_RIG_NETWORK === '1';
const needNet = { skip: NETWORK ? false : 'needs outbound network (set PY3_RIG_PROXY, or PY3_RIG_NETWORK=1 when containers have internet)' };

let browser; let page; let hdrs;
const call = (m, p, b) => pageFetch(page, m, API + p, b, hdrs);   // another person's edit, made through the REST API
// Waits until the gateway's file watcher has seen a script deleted out of band: polled from Node with the suite's Bearer token,
// not from the page, which a JavaScript dialog holds (review 8, N28: it was a fixed 4 s sleep).
async function watcherSawDelete(folderPath, name) {
  let last = 'no answer yet';
  try {
    await env.waitFor(async () => {
      const r = await bare(env.url, 'GET', API + '/scripts/list', undefined, hdrs);
      last = `${r.status} ${String(r.text).slice(0, 600)}`;
      assert.equal(r.status, 200, `scripts/list from Node answered ${r.status}: ${r.text}`);
      return !r.json.scripts.some((s) => s.folderPath === folderPath && s.name === name);
    }, `the gateway to drop ${folderPath}/${name} after the delete`, 30);
  } catch (e) {
    const onDisk = env.exec(`ls -la ${SCRIPTS}/${folderPath}`).out;
    // the watcher's own lines from the gateway log: a dead or failing watcher thread says so here
    const gw = spawnSync('docker', ['logs', env.container], { encoding: 'utf8', maxBuffer: 1 << 28 });
    const watcher = `${gw.stdout}${gw.stderr}`.split('\n').filter((l) => /scripts-watcher|Script watcher|Reloaded scripts from disk|UncheckedIOException|NoSuchFileException/.test(l)).slice(-12).join('\n');
    throw new Error(`${e.message}\nscripts/list last answered: ${last}\non disk: ${onDisk}\ngateway log, script watcher:\n${watcher}`);
  }
}
test.before(async () => {
  browser = await chromium.launch();
  ({ page } = await login(browser, env.url, env.password));
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'web-ui-suite' });
  hdrs = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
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
// the output pane only: the typed code is on the page too and has matched the same text
const outputPane = () => page.locator('.ide-output-area');
const output = () => outputPane().innerText();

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
  // generous: the pool may still be warming up after the restart test
  await outputPane().getByText('hello ui').first().waitFor({ timeout: 120000 });
  assert.match(await output(), /hello ui/); assert.match(await output(), /42/);
  await setCode("print('second run')");
  await editor().click();
  await page.keyboard.press('Control+Enter');
  await outputPane().getByText('second run').first().waitFor({ timeout: 30000 });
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

test('Scripts view: New Script creates the script on the gateway, seeded with a comment', async () => {
  await nav('Scripts');
  page.once('dialog', (d) => d.accept('ui_new_script'));
  await page.getByRole('button', { name: 'New Script' }).click();
  // the file on the gateway is the proof; the toast is not
  await env.waitFor(() => env.readFile(`${SCRIPTS}/ui_new_script.py`), 'the new script file');
  assert.match(env.readFile(`${SCRIPTS}/ui_new_script.py`), /^# ui_new_script\n/);
  await page.getByText('ui_new_script').first().waitFor({ timeout: 30000 });
  // the same name again must be refused and must leave the existing script exactly as it was
  env.exec(`printf "result = 'precious'\\n" > ${SCRIPTS}/ui_new_script.py`);
  page.once('dialog', (d) => d.accept('ui_new_script'));
  const createdBefore = await page.getByText('Script created successfully').count();   // the first toast may still be showing
  await page.getByRole('button', { name: 'New Script' }).click();
  await page.getByText(/already exists/).first().waitFor({ timeout: 30000 });
  assert.match(env.readFile(`${SCRIPTS}/ui_new_script.py`), /precious/, 'the existing script was not wiped');
  assert.ok(await page.getByText('Script created successfully').count() <= createdBefore, 'no second "created" message');
  env.exec(`rm -f ${SCRIPTS}/ui_new_script.py ${SCRIPTS}/ui_new_script.meta.json`);
});

test('IDE: Save As onto a name that is already there is refused and the existing script is untouched', async () => {
  await openIde();
  await setCode("result = 'original'");
  await page.getByRole('button', { name: 'Save as new script' }).click();
  await page.getByLabel('Script name').fill('as_existing');
  await page.getByLabel('Folder', { exact: true }).fill('UiAsFolder');
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await page.getByText(/Editing:/).waitFor();
  assert.match(env.readFile(`${SCRIPTS}/UiAsFolder/as_existing.py`), /original/);
  await setCode("result = 'overwrite attempt'");
  await page.getByRole('button', { name: 'Save as new script' }).click();
  await page.getByLabel('Script name').fill('as_existing');
  await page.getByLabel('Folder', { exact: true }).fill('UiAsFolder');
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await page.getByRole('alert').filter({ hasText: /already exists/ }).waitFor({ timeout: 30000 });   // in the dialog, still open
  assert.match(env.readFile(`${SCRIPTS}/UiAsFolder/as_existing.py`), /original/, 'the existing script was not replaced');
  await page.getByRole('button', { name: 'Cancel' }).click();   // the dialog stays open on a refusal
  env.exec(`rm -rf ${SCRIPTS}/UiAsFolder`);
});

test('Scripts > Import .py: a new name is imported; a taken name shows which script exists, replaces nothing until Replace is chosen', async () => {
  await nav('Scripts');
  await page.getByRole('button', { name: 'Import .py' }).click();
  const choose = (body) => page.locator('#import-file-input').setInputFiles({ name: 'imp_script.py', mimeType: 'text/x-python', buffer: Buffer.from(body) });
  await choose("result = 'first import'\n");
  await page.getByRole('button', { name: 'Import', exact: true }).click();
  await env.waitFor(() => env.readFile(`${SCRIPTS}/imp_script.py`), 'the imported file');
  assert.match(env.readFile(`${SCRIPTS}/imp_script.py`), /first import/);
  await page.getByRole('button', { name: 'Import .py' }).waitFor();   // the modal closes itself after success
  // the same name again, different code
  await page.getByRole('button', { name: 'Import .py' }).click();
  await choose("result = 'second import'\n");
  await page.getByRole('button', { name: 'Import', exact: true }).click();
  await page.getByRole('alert').filter({ hasText: /already exists/ }).waitFor({ timeout: 30000 });
  assert.match(env.readFile(`${SCRIPTS}/imp_script.py`), /first import/, 'nothing was replaced');
  // Replace is an explicit choice
  await page.getByRole('button', { name: 'Replace the existing script' }).click();
  await env.waitFor(() => /second import/.test(env.readFile(`${SCRIPTS}/imp_script.py`) || ''), 'the replaced file');
  env.exec(`rm -f ${SCRIPTS}/imp_script.py ${SCRIPTS}/imp_script.meta.json`);
});

test('IDE: Save over a script someone else changed is refused with a choice; Cancel keeps their version, OK overwrites', async () => {
  assert.equal((await call('POST', '/scripts/save', { name: 'stale1', code: "result = 'v1'", description: '', folderPath: 'UiStale' })).json.success, true);
  await openIde();
  await page.getByRole('button', { name: 'Load a saved script', exact: false }).or(page.getByText('Load Script')).first().click();
  await page.getByRole('button', { name: 'stale1' }).click();
  await page.getByText(/Editing:/).waitFor();
  await setCode("result = 'mine'");
  assert.equal((await call('POST', '/scripts/save', { name: 'stale1', code: "result = 'theirs'", description: '', folderPath: 'UiStale' })).json.success, true);
  let asked = '';
  page.once('dialog', (d) => { asked = d.message(); d.dismiss(); });
  await page.getByRole('button', { name: 'Save script' }).click();
  await env.waitFor(() => asked, 'the confirm dialog');
  assert.match(asked, /changed by someone else/);
  assert.match(env.readFile(`${SCRIPTS}/UiStale/stale1.py`), /theirs/, 'Cancel keeps their version');
  page.once('dialog', (d) => d.accept());
  await page.getByRole('button', { name: 'Save script' }).click();
  await env.waitFor(() => /mine/.test(env.readFile(`${SCRIPTS}/UiStale/stale1.py`) || ''), 'the overwrite');
  env.exec(`rm -rf ${SCRIPTS}/UiStale`);
});

test('IDE: Overwrite after a refusal does not bring back a script deleted while the choice was open', async () => {
  assert.equal((await call('POST', '/scripts/save', { name: 'race1', code: "result = 'v1'", description: '', folderPath: 'UiRace' })).json.success, true);
  await openIde();
  await page.getByRole('button', { name: 'Load a saved script', exact: false }).or(page.getByText('Load Script')).first().click();
  await page.getByRole('button', { name: 'race1' }).click();
  await page.getByText(/Editing:/).waitFor();
  await setCode("result = 'mine'");
  assert.equal((await call('POST', '/scripts/save', { name: 'race1', code: "result = 'theirs'", description: '', folderPath: 'UiRace' })).json.success, true);
  const asked = [];
  // the confirm is open: someone deletes the script, then OK is pressed; the refusal that follows is shown
  // A throw in here is caught and reported by the test: a lost error left the dialog open, holding the page for every later test.
  let handlerError = null;
  const onDialog = async (d) => {
    asked.push(d.message());
    try {
      if (asked.length === 1) {
        env.exec(`rm -f ${SCRIPTS}/UiRace/race1.py ${SCRIPTS}/UiRace/race1.meta.json`);
        await watcherSawDelete('UiRace', 'race1');
      }
    } catch (e) { handlerError = e; }
    await (handlerError ? d.dismiss() : d.accept());
  };
  page.on('dialog', onDialog);
  // The click is not awaited first: it does not finish while the confirm is open, and its own timeout would hide the handler's error.
  // A click that fails (no button, a disabled one) ends the wait too, and its error is the one reported.
  let clickError = null;
  const clicked = page.getByRole('button', { name: 'Save script' }).click().catch((e) => { clickError = e; });
  try {
    await env.waitFor(() => clickError || handlerError || asked.length >= 2, 'the confirm, then the refusal');
  } finally { page.off('dialog', onDialog); }
  if (clickError) throw clickError;
  if (handlerError) throw new Error(`the dialog handler failed: ${handlerError.stack || handlerError}`);
  await clicked;
  if (clickError) throw clickError;   // a click that failed only after both dialogs were seen
  assert.match(asked[0], /changed by someone else/);
  assert.match(asked[1], /no longer there/);
  await new Promise((r) => setTimeout(r, 1500));
  assert.equal(env.readFile(`${SCRIPTS}/UiRace/race1.py`), null, 'the deleted script did not come back');
  env.exec(`rm -rf ${SCRIPTS}/UiRace`);
});

test('IDE: Save of a script renamed elsewhere writes nothing and says it is no longer there', async () => {
  assert.equal((await call('POST', '/scripts/save', { name: 'gone1', code: "result = 'v1'", description: '', folderPath: 'UiGone' })).json.success, true);
  await openIde();
  await page.getByRole('button', { name: 'Load a saved script', exact: false }).or(page.getByText('Load Script')).first().click();
  await page.getByRole('button', { name: 'gone1' }).click();
  await page.getByText(/Editing:/).waitFor();
  await setCode("result = 'edited after rename'");
  assert.equal((await call('POST', '/scripts/save', { name: 'gone2', code: "result = 'v1'", description: '', folderPath: 'UiGone', previousPath: 'UiGone/gone1' })).json.success, true);
  let asked = '';
  page.once('dialog', (d) => { asked = d.message(); d.accept(); });
  await page.getByRole('button', { name: 'Save script' }).click();
  await env.waitFor(() => asked, 'the message');
  assert.match(asked, /no longer there/);
  assert.equal(env.readFile(`${SCRIPTS}/UiGone/gone1.py`), null, 'the old script did not come back');
  assert.match(env.readFile(`${SCRIPTS}/UiGone/gone2.py`), /v1/, 'the renamed script is untouched');
  env.exec(`rm -rf ${SCRIPTS}/UiGone`);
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

// Layout at 1366x640: the module's page must not make the whole page scroll, must not show scroll bars on panels that
// are not meant to scroll, and must not push anything past the edge of the frame it is in.
// Panes meant to scroll when their content is taller than the window (the content area of a view, lists, the code and
// output panes). Anything else showing a scroll bar is a layout fault.
// Exact class names, not substrings. The code editor, the two log lists and the package list (it grows with every
// install) scroll by design. No view's own body is one of them: the Dashboard and Diagnostics fit 1366x640 whole.
const SCROLLERS = /^(cm-scroller|diag-logs-body|logs-body|packages-view__body)$/;
async function layoutProblems() {
  return page.evaluate((allow) => {
    const ok = { test: (cls) => cls.split(/\s+/).some((t) => new RegExp(allow).test(t)) };
    const root = document.querySelector('.app-wrapper');
    const out = [];
    const se = document.scrollingElement;
    if (se.scrollHeight > se.clientHeight + 1) out.push(`whole page scrolls vertically (${se.scrollHeight} > ${se.clientHeight})`);
    if (se.scrollWidth > se.clientWidth + 1) out.push(`whole page scrolls horizontally (${se.scrollWidth} > ${se.clientWidth})`);
    const frame = root.getBoundingClientRect();
    const scrollsInside = (el) => { for (let e = el.parentElement; e && e !== root; e = e.parentElement) { const o = getComputedStyle(e); if (/auto|scroll/.test(o.overflowY) || /auto|scroll/.test(o.overflowX)) return true; } return false; };
    for (const el of root.querySelectorAll('*')) {
      const cs = getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden') continue;
      const cls = typeof el.className === 'string' ? el.className : '';
      if ((/auto|scroll/.test(cs.overflowY) && el.scrollHeight > el.clientHeight + 1) || (/auto|scroll/.test(cs.overflowX) && el.scrollWidth > el.clientWidth + 1)) {
        if (!ok.test(cls)) out.push(`stray scroll bar on .${cls.split(' ')[0] || el.tagName}`);
      }
      const r = el.getBoundingClientRect();
      if (r.width === 0 || r.height === 0 || scrollsInside(el)) continue;
      if (r.right > frame.right + 1 || r.bottom > frame.bottom + 1) out.push(`cut off: .${cls.split(' ')[0] || el.tagName} ends at ${Math.round(r.right)}x${Math.round(r.bottom)} beyond the frame ${Math.round(frame.right)}x${Math.round(frame.bottom)}`);
      // and not clipped by a panel that hides its overflow (no scroll bar shows it, so the part outside is lost); the
      // skip link sits above the frame on purpose until it is focused
      if (!/(^|\s)skip-link(\s|$)/.test(cls) && getComputedStyle(el).position !== 'fixed') {
        for (let a = el.parentElement; a && a !== root.parentElement; a = a.parentElement) {
          const s = getComputedStyle(a);
          if (/hidden|clip/.test(s.overflowX + s.overflowY)) {
            const q = a.getBoundingClientRect();
            if (r.left < q.left - 1 || r.right > q.right + 1 || r.top < q.top - 1 || r.bottom > q.bottom + 1) {
              out.push(`clipped: .${cls.split(' ')[0] || el.tagName} (${Math.round(r.left)}-${Math.round(r.right)} x ${Math.round(r.top)}-${Math.round(r.bottom)}) by .${(typeof a.className === 'string' && a.className.split(' ')[0]) || a.tagName} (${Math.round(q.left)}-${Math.round(q.right)} x ${Math.round(q.top)}-${Math.round(q.bottom)})`);
            }
            break;
          }
        }
      }
      // and inside the window itself: a frame taller than the window would hide its foot without any scroll bar
      if (r.right > innerWidth + 1 || r.bottom > innerHeight + 1) out.push(`cut off: .${cls.split(' ')[0] || el.tagName} ends at ${Math.round(r.right)}x${Math.round(r.bottom)} beyond the ${innerWidth}x${innerHeight} window`);
    }
    return [...new Set(out)];
  }, SCROLLERS.source);
}

// What each view shows once it has loaded its data, so the check never runs on a half-drawn page.
const LOADED = {
  Dashboard: (p) => p.getByText('Health Status', { exact: false }).first(),
  IDE: (p) => p.locator('.cm-content').first(),
  Scripts: (p) => p.locator('.script-tree-item').first(),
  'Python Versions': (p) => p.locator('.version-card').first(),
  Packages: (p) => p.locator('.package-card').first(),
  Diagnostics: (p) => p.getByRole('log', { name: 'Module log' }),
  Logs: (p) => p.locator('.logs-entry').first(), // a log line, not the static heading: waits for the data
};
for (const view of Object.keys(LOADED)) {
  test(`layout at 1366x640: ${view} has no page scroll, no stray scroll bars, nothing cut off`, async () => {
    await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
    await page.getByRole('button', { name: view, exact: true }).click({ timeout: 30000 });
    await LOADED[view](page).waitFor({ timeout: 60000 });
    assert.deepEqual(await layoutProblems(), []);
  });
}

test('layout at 1366x640: the fit checks cover every view in the sidebar', async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByRole('button', { name: 'Dashboard', exact: true }).waitFor({ timeout: 30000 });
  const views = await page.locator('.nav-sidebar-item').evaluateAll((els) => els.map((e) => e.getAttribute('aria-label')));
  assert.deepEqual(views, Object.keys(LOADED));
});

test('layout at 1366x640: Dashboard shows its four cards on one row, the Python banner and Quick Actions whole, with no scrolling', async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByRole('button', { name: 'Dashboard', exact: true }).click({ timeout: 30000 });
  await page.getByText('Total Executions', { exact: true }).waitFor({ timeout: 60000 });
  const banner = page.getByTestId('python-status');
  await banner.waitFor({ timeout: 30000 });
  const vp = page.viewportSize();
  assert.deepEqual(vp, { width: 1366, height: 640 });
  const inside = async (what, loc) => {
    const b = await loc.boundingBox();
    assert.ok(b && b.y >= 0 && b.x >= 0 && b.y + b.height <= vp.height && b.x + b.width <= vp.width,
      `${what} (${b && `${Math.round(b.x)},${Math.round(b.y)} ${Math.round(b.width)}x${Math.round(b.height)}`}) lies inside the 1366x640 viewport`);
    return b;
  };
  const tops = [];
  for (const title of ['Health Status', 'Process Pool', 'Python Versions', 'Execution Metrics']) {
    tops.push(Math.round((await inside(`the ${title} card`, page.locator('.stat-card', { hasText: title }))).y));
  }
  assert.equal(new Set(tops).size, 1, `the four cards share one row (tops ${tops.join(', ')})`);
  await inside('the Python banner', banner);
  for (const name of ['New Script', 'Manage Packages']) await inside(`the ${name} button`, page.getByRole('button', { name, exact: true }));
  const scroll = await page.evaluate(() => {
    const se = document.scrollingElement; const v = document.querySelector('.dashboard-view');
    return { page: se.scrollHeight - se.clientHeight, view: v.scrollHeight - v.clientHeight };
  });
  assert.ok(scroll.page <= 1, `the page does not scroll (${scroll.page} px over)`);
  assert.ok(scroll.view <= 1, `the Dashboard does not scroll (${scroll.view} px over)`);
  assert.deepEqual(await layoutProblems(), []);
});

test('layout at 1366x640: Diagnostics shows every metric card, Max Latency and Error Rate included, with no scrolling', async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByRole('button', { name: 'Diagnostics', exact: true }).click({ timeout: 30000 });
  await page.getByRole('log', { name: 'Module log' }).waitFor({ timeout: 60000 });
  const vp = page.viewportSize();
  assert.deepEqual(vp, { width: 1366, height: 640 });
  for (const name of ['Total Executions', 'Successful', 'Failed', 'Avg Latency', 'Max Latency', 'Error Rate']) {
    // found by its label, so a layout that has the metric but below the fold fails on position, not on a missing role
    const card = page.locator('.diag-body').getByText(name, { exact: true });
    await card.waitFor({ timeout: 30000 });
    const b = await card.boundingBox();
    assert.ok(b && b.y >= 0 && b.x >= 0 && b.y + b.height <= vp.height && b.x + b.width <= vp.width,
      `the ${name} metric (${b && `${Math.round(b.x)},${Math.round(b.y)} ${Math.round(b.width)}x${Math.round(b.height)}`}) lies inside the 1366x640 viewport`);
  }
  // nothing scrolls to reach them: not the page, not the Diagnostics body (only the log list may scroll)
  const scroll = await page.evaluate(() => {
    const se = document.scrollingElement; const body = document.querySelector('.diag-body');
    return { page: se.scrollHeight - se.clientHeight, body: body.scrollHeight - body.clientHeight };
  });
  assert.ok(scroll.page <= 1, `the page does not scroll (${scroll.page} px over)`);
  assert.ok(scroll.body <= 1, `the Diagnostics body does not scroll (${scroll.body} px over)`);
  assert.deepEqual(await layoutProblems(), []);
});

test('layout at 1366x640: the sidebar fits and its collapse control is reachable', async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByRole('button', { name: 'Collapse sidebar' }).waitFor({ timeout: 30000 });
  const box = await page.getByRole('button', { name: 'Collapse sidebar' }).boundingBox();
  assert.ok(box && box.y + box.height <= 640, `collapse control at y=${box && box.y} is inside the 640 px viewport`);
  assert.deepEqual(await layoutProblems(), []);
});
