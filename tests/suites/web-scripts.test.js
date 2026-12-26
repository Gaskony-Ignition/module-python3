// The Scripts page, one button at a time, in a real browser at 1366x640. Each test does what a person does and checks where
// it lands: a file on the gateway, the clipboard, a downloaded file. A toast is never the evidence.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const { spawnSync } = require('node:child_process');
const env = require('../lib/env');
const { chromium, login, pageFetch, bare, API, AUTH } = require('../lib/gateway');

const SCRIPTS = '/usr/local/bin/ignition/data/python3-integration/scripts';
let browser; let page; let hdrs;
const call = (m, p, b) => pageFetch(page, m, API + p, b, hdrs);
const save = (b) => call('POST', '/scripts/save', { description: '', ...b });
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
  await page.context().grantPermissions(['clipboard-read', 'clipboard-write'], { origin: env.url });
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'web-scripts-suite' });
  hdrs = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
});
test.after(async () => { env.exec(`rm -rf ${SCRIPTS}/WtF ${SCRIPTS}/WtG ${SCRIPTS}/wt_*`); await browser.close(); });

const openScripts = async () => {
  await page.goto(`${env.url}/app/python3-ide`, { waitUntil: 'load' });
  await page.getByRole('button', { name: 'Scripts', exact: true }).click({ timeout: 30000 });
  await page.locator('.script-tree-item').first().waitFor({ timeout: 30000 });
};
const row = (name) => page.locator('.script-tree-item', { has: page.locator('.script-tree-item-name', { hasText: new RegExp(`^${name}$`) }) }).first();
const select = async (name) => { await row(name).click(); await page.locator('.script-detail-name', { hasText: new RegExp(`^${name}$`) }).waitFor({ timeout: 30000 }); };
const disk = (rel) => env.readFile(`${SCRIPTS}/${rel}`);

test('Script detail: Edit, change code and description, Save writes the file and its description', async () => {
  assert.equal((await save({ name: 'wt_edit', code: "result = 'before'", description: 'old text', folderPath: 'WtF' })).json.success, true);
  await openScripts(); await select('wt_edit');
  await page.locator('button[title="Edit script"]').click();
  await page.locator('.script-detail-editor').fill("result = 'after edit'");
  await page.locator('.script-detail-desc-input').fill('new text');
  await page.locator('button[title="Save script"]').click();
  await env.waitFor(() => /after edit/.test(disk('WtF/wt_edit.py') || ''), 'the saved code');
  assert.match(disk('WtF/wt_edit.meta.json'), /"description": "new text"/);
  await page.locator('button[title="Edit script"]').waitFor();   // back to read-only
  assert.match(await page.locator('.script-detail-code-block').innerText(), /after edit/);
});

test('Script detail: Save over a script someone else changed asks; OK after a delete meanwhile writes nothing', async () => {
  assert.equal((await save({ name: 'wt_race', code: "result = 'v1'", folderPath: 'WtF' })).json.success, true);
  await openScripts(); await select('wt_race');
  await page.locator('button[title="Edit script"]').click();
  await page.locator('.script-detail-editor').fill("result = 'mine'");
  assert.equal((await save({ name: 'wt_race', code: "result = 'theirs'", folderPath: 'WtF' })).json.success, true);
  // Cancel keeps their version
  let asked = '';
  page.once('dialog', (d) => { asked = d.message(); d.dismiss(); });
  await page.locator('button[title="Save script"]').click();
  await env.waitFor(() => asked, 'the confirm dialog');
  assert.match(asked, /changed by someone else/);
  assert.match(disk('WtF/wt_race.py'), /theirs/, 'Cancel keeps their version');
  await page.getByRole('alert').filter({ hasText: /Not saved: .*changed by someone else/ }).waitFor();
  assert.equal(await page.locator('.script-detail-editor').inputValue(), "result = 'mine'", 'the edit is still open');
  // OK, after someone deleted it while the confirm was open: nothing comes back, and the refusal is shown
  const said = [];
  // A throw in here is caught and reported by the test: a lost error left the dialog open, holding the page for every later test.
  let handlerError = null;
  const onDialog = async (d) => {
    said.push(d.message());
    try {
      if (said.length === 1) {
        env.exec(`rm -f ${SCRIPTS}/WtF/wt_race.py ${SCRIPTS}/WtF/wt_race.meta.json`);
        await watcherSawDelete('WtF', 'wt_race');
      }
    } catch (e) { handlerError = e; }
    await (handlerError ? d.dismiss() : d.accept());
  };
  page.on('dialog', onDialog);
  // The click is not awaited first: it does not finish while the confirm is open, and its own timeout would hide the handler's error.
  // A click that fails (no button, a disabled one) ends the wait too, and its error is the one reported.
  let clickError = null;
  const clicked = page.locator('button[title="Save script"]').click().catch((e) => { clickError = e; });
  try {
    await env.waitFor(() => clickError || handlerError || said.length >= 2, 'the confirm, then the refusal');
  } finally { page.off('dialog', onDialog); }
  if (clickError) throw clickError;
  if (handlerError) throw new Error(`the dialog handler failed: ${handlerError.stack || handlerError}`);
  await clicked;
  if (clickError) throw clickError;   // a click that failed only after both dialogs were seen
  assert.match(said[0], /changed by someone else/);
  assert.match(said[1], /no longer there/);
  await new Promise((r) => setTimeout(r, 1500));
  assert.equal(disk('WtF/wt_race.py'), null, 'the deleted script did not come back');
});

test('Script detail: Cancel editing throws the edit away and writes nothing', async () => {
  await openScripts(); await select('wt_edit');
  await page.locator('button[title="Edit script"]').click();
  await page.locator('.script-detail-editor').fill("result = 'abandoned'");
  await page.locator('button[title="Cancel editing"]').click();
  assert.match(await page.locator('.script-detail-code-block').innerText(), /after edit/);
  assert.doesNotMatch(disk('WtF/wt_edit.py'), /abandoned/);
});

test('Script detail: renaming in the edit box renames the file and leaves no copy', async () => {
  await openScripts(); await select('wt_edit');
  await page.locator('button[title="Edit script"]').click();
  await page.getByLabel('Script name').fill('wt_edit_renamed');
  await page.locator('button[title="Save script"]').click();
  await env.waitFor(() => disk('WtF/wt_edit_renamed.py'), 'the renamed file');
  assert.equal(disk('WtF/wt_edit.py'), null, 'the old name is gone');
  assert.match(disk('WtF/wt_edit_renamed.py'), /after edit/);
});

test('Script detail: Copy puts the code on the clipboard', async () => {
  await openScripts(); await select('wt_edit_renamed');
  await page.locator('button[title="Copy code"]').click();
  await env.waitFor(async () => (await page.evaluate(() => navigator.clipboard.readText())).includes('after edit'), 'the clipboard');
});

test('Script detail: Export downloads the script as <name>.py with its code', async () => {
  await openScripts(); await select('wt_edit_renamed');
  const [dl] = await Promise.all([page.waitForEvent('download'), page.locator('button[title="Export as .py"]').click()]);
  assert.equal(dl.suggestedFilename(), 'wt_edit_renamed.py');
  assert.match(fs.readFileSync(await dl.path(), 'utf8'), /after edit/);
});

test('Scripts tree: filter narrows the list to the names that match', async () => {
  assert.equal((await save({ name: 'wt_alpha', code: 'result = 1' })).json.success, true);
  assert.equal((await save({ name: 'wt_beta', code: 'result = 2' })).json.success, true);
  await openScripts();
  await page.getByPlaceholder('Filter scripts...').fill('wt_alp');
  await row('wt_alpha').waitFor();
  assert.equal(await row('wt_beta').count(), 0, 'the other script is hidden');
  await page.getByPlaceholder('Filter scripts...').fill('');
  await row('wt_beta').waitFor();
});

test('Scripts tree: selecting a script shows its code; Refresh finds a script added on the gateway', async () => {
  await openScripts(); await select('wt_alpha');
  assert.match(await page.locator('.script-detail-code-block').innerText(), /result = 1/);
  env.exec(`printf "result = 3\\n" > ${SCRIPTS}/wt_handmade.py`, 'ignition');
  await env.waitFor(async () => { await page.getByRole('button', { name: 'Refresh scripts' }).click(); return (await row('wt_handmade').count()) > 0; }, 'the tree refresh to list the hand-made script');
  await page.getByRole('button', { name: 'Refresh', exact: true }).click();   // the header's Refresh also works
  await row('wt_handmade').waitFor();
});

test('Scripts tree: a folder collapses and expands', async () => {
  await openScripts();
  const header = page.locator('.script-tree-folder-header', { hasText: 'WtF' }).first();
  await header.waitFor();
  const before = await header.getAttribute('aria-expanded');
  await header.click();
  assert.notEqual(await header.getAttribute('aria-expanded'), before);
  await header.click();
  assert.equal(await header.getAttribute('aria-expanded'), before);
});

test('Scripts tree: rename a script with the pencil; the file is renamed on the gateway', async () => {
  await openScripts();
  await row('wt_beta').hover();
  await page.locator('span[aria-label="Rename wt_beta"]').click();
  await page.locator('.script-tree-rename-input').fill('wt_beta2');
  await page.keyboard.press('Enter');
  await env.waitFor(() => disk('wt_beta2.py'), 'the renamed file');
  assert.equal(disk('wt_beta.py'), null);
});

test('Scripts tree: move a script into a folder; the file moves and no copy stays', async () => {
  await openScripts();
  await row('wt_beta2').hover();
  await page.locator('span[aria-label="Move wt_beta2"]').click();
  await page.locator('.script-move-option', { hasText: 'WtF' }).click();
  await env.waitFor(() => disk('WtF/wt_beta2.py'), 'the moved file');
  assert.equal(disk('wt_beta2.py'), null, 'the top-level copy is gone');
});

test('Scripts: New Folder, then New Script inside it, creates the file in that folder', async () => {
  await openScripts();
  page.once('dialog', (d) => d.accept('WtG'));
  await page.getByRole('button', { name: 'New Folder' }).click();
  await page.locator('.script-tree-folder-header', { hasText: 'WtG' }).click();   // select it
  page.once('dialog', (d) => d.accept('wt_in_new_folder'));
  await page.getByRole('button', { name: 'New Script' }).click();
  await env.waitFor(() => disk('WtG/wt_in_new_folder.py'), 'the script in the new folder');
});

// The run limit (100 a minute) is kept per address, and everything from one address counts together: here the browser and
// the suites, all from 127.0.0.1; on a site, every user behind one proxy. The page's session request must not be one of
// them, or a page opened in a busy minute is refused its token and cannot save, so a rename never lands. This fills that
// minute's limit with real runs from the same address first, then renames from a freshly loaded page.
test('Scripts tree: a page opened after 100 runs in a minute from the same address still renames a script', async () => {
  assert.equal((await save({ name: 'wt_busy', code: 'result = 5' })).json.success, true);
  const evalNow = () => bare(env.url, 'POST', API + '/eval', { expression: '1+1' }, hdrs);
  let refused = null;
  for (let i = 0; i < 150 && !refused; i++) {
    const r = await evalNow();
    if (/Rate limit exceeded/.test(r.text)) refused = r;
    else assert.equal(r.status, 200, `eval ${i} answered ${r.status}: ${r.text}`);
  }
  assert.ok(refused, 'the run limit was reached (150 runs in a row were all accepted)');
  try {
    await openScripts();
    await row('wt_busy').hover();
    await page.locator('span[aria-label="Rename wt_busy"]').click();
    await page.locator('.script-tree-rename-input').fill('wt_busy2');
    await page.keyboard.press('Enter');
    await env.waitFor(() => disk('wt_busy2.py'), 'the renamed file', 30).catch(async (e) => {
      const banner = page.getByTestId('role-banner');
      throw new Error(`${e.message}; the page's banner: ${(await banner.count()) ? await banner.innerText() : '(none)'}`);
    });
    assert.equal(disk('wt_busy.py'), null);
  } finally {
    // leave the limit as it was for the suites after this one: wait for the minute to pass
    await env.waitFor(async () => (await evalNow()).status === 200, 'the run limit to reset', 90);
  }
});
