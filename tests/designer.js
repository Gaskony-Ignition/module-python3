// The Designer suite: the real Ignition Designer (8.3.10, or 2027 when IGNITION_IMAGE names it; Swing), in a container, signed in to a throwaway gateway with
// this module installed. Every step is real X input (xdotool) into the Designer, and every check reads the outcome where
// it lands: the script files on the gateway, the Swing text the Designer shows, a file the Designer wrote, the clipboard.
//
//   node tests/designer.js                         # the unsigned build in build/ (./gradlew assemble)
//   PY3_MODL=/abs/Python3-x.y.z.modl node tests/designer.js   # the signed release file (see tests/rig.js)
//
// Where it runs (all on this machine; it needs Docker, Xvfb, xdotool, xclip, openbox and a JDK 17+ for javac/jar):
//   - the gateway comes from tests/rig.js (the same throwaway gateway as `node tests/run.js`, with the Py3Fixture
//     project), and is removed when the run ends, pass or fail. PY3_RIG_PROXY/PY3_RIG_CA work as they do there.
//   - the Designer is the image built from tests/designer-image (the gateway image's own launch client and Linux runtime,
//     plus X libraries), started with --network host. The launch client downloads the Designer from the gateway, as the
//     native Designer Launcher does, and the Designer starts with tests/designer-probe/Probe.java as a Java agent: it
//     reports where each window, button, text and tree row is and what it says. It only reads; every click and keystroke
//     is xdotool at the place it reports.
//   - the display is an Xvfb this suite starts (1920x1080) with openbox as the window manager; the container gets its socket.
//
// DZ_SHOTS=<dir> saves a screenshot after each test. DZ_KEEP=1 leaves the gateway, the Designer and the display up.
// Required by tests/designer-screenshots.js, this file only provides its helpers: no test is registered.
const test = require.main === module ? require('node:test') : Object.assign(() => {}, { before() {}, after() {}, afterEach() {} });
const assert = require('node:assert/strict');
const { spawn, spawnSync } = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const net = require('node:net');
const os = require('node:os');
const path = require('node:path');
const { withGateway, tmp, IMAGE: GATEWAY_IMAGE, imageTag } = require('./rig');
const { requireJdk } = require('./lib/jdk');
const fixture = require('./fixtures/project');

const E = process.env;
// Built on the gateway's own image, so the launch client and Java runtime are the ones that gateway version ships
const IMAGE = `py3-designer:${imageTag(GATEWAY_IMAGE)}`;
const C = 'py3-designer';
const GW = 'py3-designer-gw';
const PROBE_PORT = 47997;
const DISPLAY = E.DZ_DISPLAY || ':77';
// DZ_SCALE=2 runs the display and the Designer at 2x (tests/designer-screenshots.js); the probe reports Designer
// coordinates, so X input is scaled by it
const SCALE = Number(E.DZ_SCALE || 1);
const PROJECT = 'Py3Fixture';
const SCRIPTS = '/usr/local/bin/ignition/data/python3-integration/scripts';
const CONSOLE = '^Python 3 Script Console v';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const state = { procs: [] };

// ── processes ─────────────────────────────────────────────────────────────────────────────────
function run(cmd, args, opts = {}) {
  const r = spawnSync(cmd, args, { encoding: 'utf8', maxBuffer: 64 << 20, timeout: 15 * 60 * 1000, ...opts });
  if (r.status !== 0 && !opts.allowFail) {
    throw new Error(`${cmd} ${args.slice(0, 5).join(' ')} failed (${r.status}): ${(r.stderr || r.stdout || '').slice(0, 800)}`);
  }
  return (r.stdout || '').trim();
}
const xenv = { ...process.env, DISPLAY };
const xdo = (...args) => run('xdotool', args.map(String), { env: xenv });
const click = (x, y, button = 1) => xdo('mousemove', Math.round(x * SCALE), Math.round(y * SCALE), 'click', button);
const dblclick = (x, y) => xdo('mousemove', Math.round(x * SCALE), Math.round(y * SCALE), 'click', '--repeat', '2', '--delay', '120', '1');
const key = (...k) => xdo('key', '--delay', '60', ...k);
const type = (text) => xdo('type', '--delay', '25', '--', text);
const activate = (title) => run('wmctrl', ['-F', '-a', title], { env: xenv, allowFail: true });
// a file or the output of a command in the gateway container
const gwsh = (cmd, user = 'ignition') => run('docker', ['exec', '-u', user, GW, 'sh', '-c', cmd], { allowFail: true });
const disk = (rel) => { const r = spawnSync('docker', ['exec', GW, 'cat', `${SCRIPTS}/${rel}`], { encoding: 'utf8' }); return r.status === 0 ? r.stdout : null; };
const meta = (rel) => JSON.parse(disk(rel));

async function waitFor(fn, ms = 20000, what = 'condition', step = 300) {
  const end = Date.now() + ms;
  let err;
  while (Date.now() < end) {
    try { const v = await fn(); if (v && !(Array.isArray(v) && !v.length)) return v; } catch (e) { err = e; }
    await sleep(step);
  }
  throw new Error(`timed out waiting for ${what}${err ? ` (last error: ${err.message})` : ''}`);
}

// ── the probe ─────────────────────────────────────────────────────────────────────────────────
function probe(...args) {
  return new Promise((resolve, reject) => {
    const s = net.connect(PROBE_PORT, '127.0.0.1');
    let out = '';
    s.setTimeout(30000, () => { s.destroy(); reject(new Error('probe timed out')); });
    s.on('connect', () => s.write(args.map((a) => String(a ?? '')).join('\t') + '\n'));
    s.on('data', (d) => { out += d; });
    s.on('error', reject);
    s.on('end', () => {
      try { const j = JSON.parse(out); if (j && j.error) reject(new Error('probe: ' + j.error)); else resolve(j); } catch (e) { reject(e); }
    });
  });
}
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const exact = (s) => `^${esc(s)}$`;
const windows = () => probe('windows');
const find = (win, cls, text = '', tip = '') => probe('find', win, cls, text, tip);
const hasWin = async (re) => (await windows()).find((w) => new RegExp(re).test(w.title));
const waitWin = (re, ms = 20000) => waitFor(() => hasWin(re), ms, `window ${re}`);
const waitGone = (re, ms = 20000) => waitFor(async () => !(await hasWin(re)), ms, `window ${re} to close`);
// the middle of the part that can be seen (a scrolled text area starts off to the left of its scroll pane)
const centre = (c) => (c.visX !== undefined
  ? [Math.round(c.visX + c.visW / 2), Math.round(c.visY + c.visH / 2)]
  : [Math.round(c.x + Math.min(c.w, c.visW || c.w) / 2), Math.round(c.y + Math.min(c.h, c.visH || c.h) / 2)]);
const texts = (win) => probe('texts', win);
// Clicks a component the probe reported, after raising its window: another window over it would take the click.
async function tap(c, buttonNo = 1) {
  if (c.window) { activate(c.window); await sleep(250); }
  click(...centre(c), buttonNo);
}
async function button(win, text, ms = 10000) {
  return waitFor(async () => (await find(win, 'AbstractButton', exact(text))).find((b) => b.showing && b.w > 0), ms, `button ${text} in ${win}`);
}
async function press(win, text) { const b = await button(win, text); await tap(b); await sleep(400); }
// The text a person sees in a window's single component of a class (the Console's editor, its output).
async function textOf(win, cls) { const c = (await find(win, cls)).find((x) => x.showing); return c ? c.text : null; }
const editor = () => textOf(CONSOLE, 'RSyntaxTextArea');
const output = () => textOf(CONSOLE, 'JTextPane');
// Fills the text fields of a dialog in order, then presses its button.
async function fillDialog(title, values, ok = 'OK') {
  await waitWin(exact(title));
  const fields = (await find(exact(title), 'JTextField')).filter((f) => f.showing).sort((a, b) => a.y - b.y);
  for (let i = 0; i < values.length; i++) {
    if (values[i] === undefined) continue;
    await tap(fields[i]);
    key('ctrl+a');
    type(values[i]);
  }
  await press(exact(title), ok);
}
// A message dialog the module shows (DarkDialog or JOptionPane): its text, then closed with its button.
async function dialogText(titleRe, ms = 20000) {
  const w = await waitWin(titleRe, ms);
  const t = (await texts(exact(w.title))).join('\n');
  return { title: w.title, text: t };
}
async function closeDialog(title, buttonText = 'OK') { await press(exact(title), buttonText); await waitGone(exact(title)); }

function shot(name) {
  if (!E.DZ_SHOTS) return;
  fs.mkdirSync(E.DZ_SHOTS, { recursive: true });
  run('import', ['-window', 'root', path.join(E.DZ_SHOTS, `${name}.png`)], { env: xenv, allowFail: true });
}

// ── the display, the image, the Designer ──────────────────────────────────────────────────────
function startDisplay() {
  for (const t of ['Xvfb', 'xdotool', 'xclip', 'wmctrl', 'javac', 'jar']) {
    if (spawnSync('sh', ['-c', `command -v ${t}`]).status !== 0) throw new Error(`${t} is not installed (the Designer suite needs Xvfb, xdotool, xclip, wmctrl, openbox and a JDK)`);
  }
  requireJdk(17);
  const x = spawn('Xvfb', [DISPLAY, '-screen', '0', `${1920 * SCALE}x${1080 * SCALE}x24`, '-nolisten', 'tcp'], { stdio: 'ignore', detached: !!E.DZ_KEEP });
  state.procs.push(x);
  return waitFor(() => fs.existsSync(`/tmp/.X11-unix/X${DISPLAY.slice(1)}`), 10000, 'Xvfb').then(() => {
    // A window manager, as a desktop has: it gives focus to the window clicked and closes windows on request.
    if (spawnSync('sh', ['-c', 'command -v openbox']).status === 0) state.procs.push(spawn('openbox', [], { env: xenv, stdio: 'ignore', detached: !!E.DZ_KEEP }));
  });
}

function buildImage() {
  const args = ['build', '-q', '--build-arg', `IGNITION_IMAGE=${GATEWAY_IMAGE}`, '-t', IMAGE, path.join(__dirname, 'designer-image')];
  if (E.PY3_RIG_PROXY) args.splice(1, 0, '--network', 'host', '--build-arg', `https_proxy=${E.PY3_RIG_PROXY}`, '--secret', `id=proxy_ca,src=${E.PY3_RIG_CA}`);
  run('docker', args, { timeout: 30 * 60 * 1000 });
}

function buildProbe() {
  const out = fs.mkdtempSync(path.join(os.tmpdir(), 'py3dz-probe-'));
  // Probe.java has UTF-8 comments: without -encoding, javac on a host with no UTF-8 locale stops on them
  run('javac', ['-encoding', 'UTF-8', '--release', '17', '-d', path.join(out, 'c'), path.join(__dirname, 'designer-probe', 'Probe.java')]);
  fs.writeFileSync(path.join(out, 'manifest'), 'Premain-Class: dprobe.Probe\nAgent-Class: dprobe.Probe\n');
  run('jar', ['cfm', path.join(out, 'dprobe.jar'), path.join(out, 'manifest'), '-C', path.join(out, 'c'), '.']);
  fs.chmodSync(out, 0o755);
  state.probeDir = out;
  return path.join(out, 'dprobe.jar');
}

// Starts the Designer for the gateway and waits for its login window.
async function startDesigner(url) {
  run('docker', ['rm', '-f', C], { allowFail: true });
  run('docker', ['run', '-d', '--name', C, '--network', 'host', '-v', '/tmp/.X11-unix:/tmp/.X11-unix',
    '-v', `${buildProbe()}:/opt/dprobe.jar:ro`, '-v', `${path.join(__dirname, 'designer-image', 'launch.sh')}:/opt/launch.sh:ro`,
    '-e', `DISPLAY=${DISPLAY}`, '-e', 'HOME=/tmp/dzhome', '-e', `JAVA_EXTRA=-Dsun.java2d.uiScale=${SCALE}`, '-e', `PROBE_PORT=${PROBE_PORT}`, '-e', `GATEWAY=${url}`,
    IMAGE, '/opt/launch.sh']);
  await waitFor(async () => (await windows()).find((w) => /^Login/.test(w.title)), 300000, 'the Designer login window', 2000);
}

async function signIn(user, password) {
  const login = await waitWin('^Login');
  const u = (await find(exact(login.title), 'JTextField')).find((c) => c.name === 'designerLogin-usernameField');
  const p = (await find(exact(login.title), 'JPasswordField')).find((c) => c.name === 'designerLogin-passwordField');
  if (!u || !p) {
    throw new Error(`the window "${login.title}" has no Designer user name and password fields (designerLogin-usernameField, designerLogin-passwordField): `
      + 'probably an identity provider sign-in screen, which this suite does not drive (the test gateway must use the classic sign-in)');
  }
  await tap(u); key('ctrl+a'); type(user);
  await tap(p); type(password);
  key('Return');
}

async function openProject() {
  await waitWin('Open/Create Project', 120000);
  const row = await waitFor(async () => {
    const t = (await probe('tables', 'Open/Create Project'))[0];
    const col = t && t.columns.findIndex((c) => c.name === 'Name');
    const r = t && t.rows.find((x) => x.cells[col] === PROJECT);
    return r && { x: t.columns[col].x + 40, y: r.y };
  }, 60000, `${PROJECT} in Open/Create Project`);
  dblclick(row.x, row.y);
  const w = await waitWin(`^${PROJECT} - .*Ignition Designer$`, 300000);
  state.main = w.title;
  await sleep(6000);
  run('wmctrl', ['-r', state.main, '-b', 'add,maximized_vert,maximized_horz'], { env: xenv, allowFail: true });
  await sleep(1500);
}

// ── the gateway, held open for the whole run ──────────────────────────────────────────────────
let release;
const held = new Promise((r) => { release = r; });
let gwRun;
const gwReady = new Promise((resolve, reject) => {
  if (require.main !== module) return;
  // DZ_ATTACH=1: work against a gateway and Designer a DZ_KEEP run left (DZ_PASSWORD from that run's output)
  if (E.DZ_ATTACH) { resolve({ url: E.DZ_URL || 'http://localhost:8088', password: E.DZ_PASSWORD }); return; }
  gwRun = withGateway({
    name: GW,
    projects: [fixture.build(tmp())],
    fn: async (g) => { resolve(g); await held; },
  }).catch((e) => { reject(e); });
});

// REST as the gateway's admin, from a logged-in browser (a test's setup and its checks of what is on the gateway)
async function restSession(url, password) {
  const { chromium, login, pageFetch, API, AUTH } = require('./lib/gateway');
  const browser = await chromium.launch();
  const { page } = await login(browser, url, password);
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'designer-suite' });
  const hdrs = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
  state.browser = browser;
  return (m, p, b) => pageFetch(page, m, API + p, b, hdrs);
}
const save = (b) => state.rest('POST', '/scripts/save', { description: '', ...b });

async function cleanup() {
  if (state.cleaned) return;
  state.cleaned = true;
  if (E.DZ_KEEP || E.DZ_ATTACH) {
    // the gateway stays only with KEEP_GATEWAY=1 as well (tests/rig.js)
    if (state.browser) await state.browser.close().catch(() => {});
    for (const p of state.procs) p.unref();
    if (release) release();
    console.log(`# kept ${C} and display ${DISPLAY}`);
    return;
  }
  if (state.browser) await state.browser.close().catch(() => {});
  run('docker', ['rm', '-f', C], { allowFail: true });
  for (const p of state.procs) p.kill();
  if (state.probeDir) fs.rmSync(state.probeDir, { recursive: true, force: true });
  if (release) release();
  if (gwRun) await gwRun;
}
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => { cleanup().finally(() => process.exit(130)); });

// The whole setting-up, for tests/designer-screenshots.js: the image, the display, the Designer signed in with the project open.
async function setUp(g) {
  state.url = g.url;
  buildImage();
  await startDisplay();
  state.rest = await restSession(g.url, g.password);
  await startDesigner(g.url);
  await signIn('admin', g.password);
  await openProject();
}
async function tearDown() { await cleanup(); }
const rest = (...a) => state.rest(...a);

const EXPORTS = { probe, find, windows, texts, waitWin, waitFor, hasWin, click, key, type, centre, exact, esc, tap, sleep, run, xenv,
  buildImage, startDisplay, buildProbe, restSession, IMAGE, PROBE_PORT,
  activate, state, DISPLAY, setUp, tearDown, save, rest, get MAIN() { return MAIN; }, get pbMenu() { return pbMenu; },
  get pbRow() { return pbRow; }, get expandPb() { return expandPb; }, get consoleOpen() { return consoleOpen; },
  get loadInConsole() { return loadInConsole; }, get press() { return press; }, get runCode() { return runCode; },
  get setCode() { return setCode; }, CONSOLE };

test.before(async () => {
  const g = await gwReady;
  state.url = g.url;
  if (E.DZ_ATTACH) {
    state.rest = await restSession(g.url, g.password);
    state.main = (await hasWin(`^${PROJECT} - .*Ignition Designer$`)).title;
    return;
  }
  if (E.DZ_KEEP) console.log(`# gateway ${g.url} (admin password on the container's py3rig.password label) (DZ_KEEP)`);
  buildImage();
  await startDisplay();
  state.rest = await restSession(g.url, g.password);
  // Scripts the steps below use, saved the way a person on the web page would
  for (const [name, code] of Object.entries(fixture.scripts)) {
    const i = name.lastIndexOf('/');
    assert.equal((await save({ name: name.slice(i + 1), folderPath: i > 0 ? name.slice(0, i) : '', code })).json.success, true);
  }
  // A second Python, so the Console's version selector has a real choice (needs the network, as `run.js` does)
  const r = await state.rest('POST', '/distributions/install', { version: '3.12' });
  assert.equal(r.json.success, true, `installing Python 3.12 for the version selector: ${r.text}`);
  await startDesigner(g.url);
  await signIn('admin', g.password);
  await openProject();
}, { timeout: 45 * 60 * 1000 });
test.after(cleanup);
test.afterEach(async (t) => {
  shot(t.name.replace(/[^a-z0-9]+/gi, '-').slice(0, 60));
  // a dialog a failed test left open would hold every later test's input: closed here (the failure is already recorded)
  for (const w of await windows()) {
    if (w.title && (w.modal || /^(Find and Replace|Python 3 Help|Python 3 Diagnostics)$/.test(w.title))) { console.log(`# closing a dialog left open: ${w.title}`); run('wmctrl', ['-F', '-c', w.title], { env: xenv, allowFail: true }); }
  }
});

// ── the Designer's own menus and panels ───────────────────────────────────────────────────────
const MAIN = () => exact(state.main);
async function menu(top, item) {
  activate(state.main);
  const m = await waitFor(async () => (await find(MAIN(), 'JMenu', exact(top))).find((x) => x.showing), 10000, `menu ${top}`);
  await tap(m);
  const it = await waitFor(async () => (await find('', 'JMenuItem', item)).find((x) => x.showing && x.w > 0), 10000, `menu item ${item}`);
  await tap(it);
}
async function popupItem(text) {
  const it = await waitFor(async () => (await find('', 'JMenuItem', exact(text))).find((x) => x.showing && x.w > 0), 10000, `popup item ${text}`);
  await tap(it);
  await sleep(300);
}
const navRows = async () => ((await probe('trees', MAIN())).find((t) => /NavTree/.test(t.renderer)) || { rows: [] }).rows;
// The Project Browser row of a Python 3 script or folder, by its path under "Python 3 Scripts" ("" is the root node).
async function pbRow(p) {
  const parts = p ? p.split('/') : [];
  const rows = await navRows();
  const root = rows.find((r) => r.text === 'Python 3 Scripts');
  if (!root) return null;
  if (!parts.length) return root;
  let i = rows.indexOf(root); let depth = root.depth;
  for (const part of parts) {
    let j = i + 1;
    while (j < rows.length && rows[j].depth > depth && !(rows[j].depth === depth + 1 && rows[j].text === part)) j++;
    if (j >= rows.length || rows[j].depth <= depth) return null;
    i = j; depth++;
  }
  return rows[i];
}
async function expandPb(p) {
  const parts = p ? p.split('/') : [];
  for (let k = 0; k <= parts.length; k++) {
    const sub = parts.slice(0, k).join('/');
    const r = await waitFor(() => pbRow(sub), 20000, `Project Browser row ${sub || 'Python 3 Scripts'}`);
    if (r.expanded) continue;
    // the browser may be rebuilding the node from the gateway at that moment: tried again, as a person would
    await waitFor(async () => {
      const row = await pbRow(sub);
      if (!row) return false;
      if (row.expanded) return true;
      activate(state.main);
      click(row.x + 20, row.y); await sleep(300); key('Right'); await sleep(1200);
      return (await pbRow(sub) || {}).expanded;
    }, 20000, `${sub || 'Python 3 Scripts'} expanded`, 500);
  }
}
async function pbMenu(p, item) {
  const parent = p.includes('/') ? p.slice(0, p.lastIndexOf('/')) : '';
  if (p) await expandPb(parent);
  const r = await waitFor(() => pbRow(p), 20000, `Project Browser row ${p}`);
  activate(state.main);
  click(r.x + 20, r.y); await sleep(200);
  click(r.x + 20, r.y, 3);
  await popupItem(item);
}
// The Project Browser refreshes from the gateway on its own after each change; this waits for the row to appear or go.
const pbHas = (p, want = true) => waitFor(async () => {
  const parent = p.includes('/') ? p.slice(0, p.lastIndexOf('/')) : '';
  try { await expandPb(parent); } catch (e) { if (want) throw e; return true; }
  return want ? !!(await pbRow(p)) : !(await pbRow(p));
}, 30000, `${p} ${want ? 'in' : 'gone from'} the Project Browser`);

// ── the Console ───────────────────────────────────────────────────────────────────────────────
async function consoleOpen() {
  const open = await hasWin(CONSOLE);
  if (open) { state.consoleTitle = open.title; activate(open.title); return; }
  await menu('Tools', '^Python 3 Script Console v');
  state.consoleTitle = (await waitWin(CONSOLE)).title;
  await sleep(1500);
}
async function setCode(code) {
  await consoleOpen();
  const ed = (await find(CONSOLE, 'RSyntaxTextArea'))[0];
  activate(state.consoleTitle);
  await tap(ed);
  // pasted, as a person pastes code in: typed line by line, the editor's own indenting would change it
  // xclip stays behind to serve the clipboard: its output is not waited for
  spawnSync('xclip', ['-selection', 'clipboard', '-i'], { env: xenv, input: code, stdio: ['pipe', 'ignore', 'ignore'] });
  key('ctrl+a', 'ctrl+v');
  await waitFor(async () => (await editor()) === code, 10000, `the editor to hold ${JSON.stringify(code)}`)
    .catch(async (e) => { throw new Error(`${e.message}; it holds ${JSON.stringify(await editor())}`); });
}
// Runs and returns the newest output block (the Console puts the newest run first).
async function runCode(how = 'button') {
  const before = await output();
  if (how === 'button') await press(CONSOLE, 'Run'); else { activate(state.consoleTitle); key('ctrl+Return'); }
  const out = await waitFor(async () => { const o = await output(); return o !== before && /run #\d+[\s\S]*\n/.test(o) && o; }, 30000, 'the run output');
  return out.split(/(?=▶ run #)/).find((b) => b.startsWith('▶ run #')).replace(/\n─+\n?$/, '\n');
}
const scriptBar = async () => (await texts(CONSOLE)).find((t) => /^Script: /.test(t));
async function loadInConsole(p) {
  await consoleOpen();
  key('ctrl+o');
  await waitWin('^Load Script$');
  const combo = (await probe('combos', '^Load Script$'))[0];
  assert.ok(combo.items.includes(p), `${p} not in the Load list: ${JSON.stringify(combo.items)}`);
  click(combo.x + 40, combo.y + combo.h / 2);
  const item = await waitFor(async () => (await probe('lists', '')).flatMap((l) => l.items).find((i) => i.text === p), 10000, `${p} in the Load list`);
  click(item.x, item.y);
  await sleep(300);
  await closeDialog('Load Script', 'OK');
  await waitFor(async () => (await scriptBar()) === `Script: ${p}`, 20000, `the Console to show Script: ${p}`);
}

// ── the tests ─────────────────────────────────────────────────────────────────────────────────
test('Tools menu: Python 3 Script Console opens and its status bar shows the gateway\'s pool and Python (health, getPoolStats, getVersion)', async () => {
  await consoleOpen();
  const t = await waitFor(async () => { const x = await texts(CONSOLE); return x.some((s) => /^Python 3\.\d+/.test(s)) && x; }, 30000, 'the status bar');
  assert.ok(t.includes('⬤ Connected'), JSON.stringify(t));
  assert.ok(t.some((s) => /^Pool: \d+\/\d+ \(\d+ avail\)$/.test(s)), JSON.stringify(t));
  assert.ok(t.some((s) => /^Python 3\.11\./.test(s)), JSON.stringify(t));
});

test('Script Console: Run (button) and Ctrl+Enter run the code on the gateway (exec)', async () => {
  await setCode('result = 6 * 7');
  assert.match(await runCode('button'), /\n42\n/);   // an int stays an int: 42, not 42.0
  await setCode('import os\nresult = os.getpid() > 0 and 43');
  assert.match(await runCode('keys'), /\n43\n/, 'Ctrl+Enter with the cursor in the code runs it');
});

test('Script Console: the Python version selector lists the gateway\'s Pythons and runs on the one chosen (getVersions)', async () => {
  const combo = await waitFor(async () => (await probe('combos', CONSOLE)).find((c) => c.items.includes('3.12')), 30000, '3.12 in the selector');
  assert.deepEqual(combo.items.slice().sort(), ['(Default)', '3.11', '3.12']);
  await setCode('import sys\nresult = "%d.%d" % sys.version_info[:2]');
  const choose = async (v) => {
    const c = (await probe('combos', CONSOLE))[0];
    click(c.x + 40, c.y + c.h / 2);
    const it = await waitFor(async () => (await probe('lists', '')).flatMap((l) => l.items).find((i) => i.text === v), 10000, `${v} in the list`);
    click(it.x, it.y);
    await waitFor(async () => (await probe('combos', CONSOLE))[0].selected === v, 5000, `${v} selected`);
  };
  await choose('3.12');
  assert.match(await runCode(), /\n3\.12\n/);
  await choose('(Default)');
  assert.match(await runCode(), /\n3\.11\n/);
});

test('Script Console: Clear (button and Ctrl+L) empties the output', async () => {
  await setCode('result = 1');
  await runCode();
  await press(CONSOLE, 'Clear');
  await waitFor(async () => (await output()) === 'Output cleared.', 5000, 'the output cleared by the button');
  await runCode();
  activate(state.consoleTitle); key('ctrl+l');
  await waitFor(async () => (await output()) === 'Output cleared.', 5000, 'the output cleared by Ctrl+L');
});

test('Script Console: Save As writes a new script in a folder; a name already there is refused and left alone (createScript)', async () => {
  await setCode('result = "designer first"');
  await press(CONSOLE, 'Save As');
  await fillDialog('Save Script As', ['DzA/first', 'from the designer']);
  await waitFor(() => disk('DzA/first.py'), 20000, 'DzA/first.py on the gateway');
  assert.equal(disk('DzA/first.py'), 'result = "designer first"');
  assert.equal(meta('DzA/first.meta.json').description, 'from the designer');
  assert.equal(await scriptBar(), 'Script: DzA/first');
  // the same name again (another case) is refused with the gateway's reason; the script is untouched
  await setCode('result = "clobber"');
  await press(CONSOLE, 'Save As');
  await fillDialog('Save Script As', ['DzA/FIRST', '']);
  const d = await dialogText('^(Error|Save Script|Save Script As)$');
  assert.match(d.text, /already exists/);
  await closeDialog(d.title);
  assert.equal(disk('DzA/first.py'), 'result = "designer first"');
});

test('Script Console: Load (Ctrl+O) lists scripts by folder and opens the one chosen (listScripts, loadScript)', async () => {
  assert.equal((await save({ name: 'report', code: 'result = "top"' })).json.success, true);
  assert.equal((await save({ name: 'report', folderPath: 'Weekly', code: 'result = "weekly"' })).json.success, true);
  await consoleOpen();
  key('ctrl+o');
  await waitWin('^Load Script$');
  const items = (await probe('combos', '^Load Script$'))[0].items;
  for (const p of ['report', 'Weekly/report', 'Fixture/add', 'DzA/first']) assert.ok(items.includes(p), `${p}: ${JSON.stringify(items)}`);
  await closeDialog('Load Script', 'Cancel');
  await loadInConsole('Weekly/report');
  assert.equal(await editor(), 'result = "weekly"');
});

test('Script Console: Save (Ctrl+S) writes the open script back and keeps its folder, description and Python (saveLoadedScript)', async () => {
  assert.equal((await save({ name: 'Daily', folderPath: 'Reports', code: 'result = 1', description: 'x', pythonVersion: '3.12' })).json.success, true);
  await loadInConsole('Reports/Daily');
  await setCode('result = 2');
  activate(state.consoleTitle); key('ctrl+s');
  await waitFor(() => disk('Reports/Daily.py') === 'result = 2', 20000, 'the saved code');
  const m = meta('Reports/Daily.meta.json');
  assert.equal(m.pythonVersion, '3.12'); assert.equal(m.description, 'x');
  assert.equal(disk('Daily.py'), null, 'no copy at the top level');
  // the same name in two folders: only the open one changes
  await loadInConsole('Weekly/report');
  await setCode('result = "weekly edited"');
  await press(CONSOLE, 'Save');
  await waitFor(() => disk('Weekly/report.py') === 'result = "weekly edited"', 20000, 'Weekly/report saved');
  assert.equal(disk('report.py'), 'result = "top"');
});

test('Script Console: Save over a script someone else changed offers Reload / Overwrite / Cancel; a script renamed away is not brought back', async () => {
  assert.equal((await save({ name: 'shared', folderPath: 'DzStale', code: 'result = "v1"' })).json.success, true);
  await loadInConsole('DzStale/shared');
  await setCode('result = "mine"');
  assert.equal((await save({ name: 'shared', folderPath: 'DzStale', code: 'result = "theirs"' })).json.success, true);
  await press(CONSOLE, 'Save');
  let d = await dialogText('^Script changed$');
  assert.match(d.text, /changed by someone else/);
  await closeDialog(d.title, 'Cancel');
  assert.equal(disk('DzStale/shared.py'), 'result = "theirs"', 'Cancel keeps their version');
  await press(CONSOLE, 'Save');
  d = await dialogText('^Script changed$');
  await closeDialog(d.title, 'Overwrite their change');
  await waitFor(() => disk('DzStale/shared.py') === 'result = "mine"', 20000, 'the overwrite');
  // renamed elsewhere, then Save: refused, nothing written, the old name does not come back
  assert.equal((await save({ name: 'moved', folderPath: 'DzStale', code: 'result = "mine"', previousPath: 'DzStale/shared' })).json.success, true);
  await setCode('result = "after the rename"');
  await press(CONSOLE, 'Save');
  d = await dialogText('^(Error|Save Script)$');
  assert.match(d.text, /no longer there/);
  await closeDialog(d.title);
  assert.equal(disk('DzStale/shared.py'), null);
  assert.equal(disk('DzStale/moved.py'), 'result = "mine"');
});

test('Script Console: Find / Replace (Ctrl+F) finds and replaces in the editor', async () => {
  await setCode('a = 6\nresult = a * 6');
  activate(state.consoleTitle); key('ctrl+Home', 'ctrl+f');
  const w = await waitWin('^Find and Replace$');
  const fields = (await find(exact(w.title), 'JTextField')).filter((f) => f.showing).sort((a, b) => a.y - b.y);
  await tap(fields[0]); key('ctrl+a'); type('6');
  await press(exact(w.title), 'Find Next');
  const ed = await waitFor(async () => { const e = (await find(CONSOLE, 'RSyntaxTextArea'))[0]; return e.selEnd > e.selStart && e; }, 5000, 'a selection');
  assert.equal(ed.text.slice(ed.selStart, ed.selEnd), '6');
  await tap(fields[1]); key('ctrl+a'); type('7');
  await press(exact(w.title), 'Replace All');
  await waitFor(async () => (await editor()) === 'a = 7\nresult = a * 7', 5000, 'both replaced');
  await press(exact(w.title), 'Close');
  await waitGone('^Find and Replace$');
  assert.match(await runCode(), /\n49(\.0)?\n/);
});

test('Script Console: Autocomplete (Ctrl+Space) offers the gateway Python\'s completions (getCompletions)', async () => {
  await setCode('import os\nos.pa');
  // the first request warms Jedi on the gateway and may come back empty (the Console waits 1.5 s at most); press again,
  // as a person would
  let items = [];
  for (let i = 0; i < 4 && !items.length; i++) {
    activate(state.consoleTitle); key('ctrl+End', 'ctrl+space');
    items = await waitFor(async () => (await probe('lists', '')).flatMap((l) => l.items).map((x) => x.text), 4000, 'the completion list').catch(() => []);
  }
  // the entry starts with the whole name ('path - module'), not Jedi's remainder ('th - ...')
  assert.ok(items.some((t) => /^path\b/.test(t.replace(/<[^>]*>/g, '').trim())), `no entry starting with 'path' among the completions: ${JSON.stringify(items)}`);
  key('Escape');
});

test('Script Console: the syntax check marks an error while typing and clears it when fixed (checkSyntax)', async () => {
  await setCode('def f(:\n    return 1');
  const n = await waitFor(() => probe('notices', CONSOLE), 20000, 'a syntax notice');
  assert.equal(n[0].line, 0, JSON.stringify(n));
  await setCode('def f():\n    return 1');
  await waitFor(async () => (await probe('notices', CONSOLE)).length === 0, 20000, 'the notice to clear');
});

test('Script Console: Split turns the editor and output side by side and back', async () => {
  const orient = async () => (await find(CONSOLE, 'JSplitPane')).filter((s) => s.showing).map((s) => s.orientation)[0];
  const before = await orient();
  await press(CONSOLE, 'Split');
  await waitFor(async () => (await orient()) !== before, 5000, 'the split to turn');
  const ed = (await find(CONSOLE, 'RSyntaxTextArea'))[0]; const out = (await find(CONSOLE, 'JTextPane'))[0];
  if ((await orient()) === 'horizontal') assert.ok(out.x > ed.x && Math.abs(out.y - ed.y) < 80, 'output beside the editor');
  await press(CONSOLE, 'Split');
  await waitFor(async () => (await orient()) === before, 5000, 'the split back');
});

test('Script Console: Theme toggles the editor between dark and light', async () => {
  const bg = async () => (await find(CONSOLE, 'RSyntaxTextArea'))[0].bg;
  const lum = (h) => { const n = parseInt(h.slice(1), 16); return ((n >> 16) & 255) * 0.3 + ((n >> 8) & 255) * 0.59 + (n & 255) * 0.11; };
  const before = await bg();
  await press(CONSOLE, 'Theme');
  const after = await waitFor(async () => { const b = await bg(); return b !== before && b; }, 5000, 'the editor colour to change');
  assert.ok((lum(before) < 128) !== (lum(after) < 128), `${before} -> ${after} is not dark <-> light`);
  await press(CONSOLE, 'Theme');
  await waitFor(async () => (await bg()) === before, 5000, 'the theme back');
});

test('Script Console: Help opens the help with how to call scripts', async () => {
  await press(CONSOLE, 'Help');
  await waitWin('^Python 3 Help$');
  const t = (await texts('^Python 3 Help$')).join('\n');
  assert.match(t, /system\.python3\.callScript/);
  run('wmctrl', ['-F', '-c', 'Python 3 Help'], { env: xenv });
  await waitGone('^Python 3 Help$');
});

test('Diagnostics dialog: Diagnostics tab (stats, impact, live log, filters, refresh) and Environment tab (Pythons, packages), read-only', async () => {
  // a two-line script in the editor: the Console's syntax check writes it to the audit log (checkSyntax)
  const marker = `dz${Date.now()}`;
  await setCode(`import statistics\nstatistics.mean([1, 2, 3])  # ${marker}`);
  await press(CONSOLE, 'Diagnostics');
  const W = '^Python 3 Diagnostics$';
  await waitWin(W);
  const value = async (label) => { const l = await find(W, 'JLabel'); const i = l.findIndex((x) => x.text === label); return i >= 0 ? l[i + 1].text : null; };
  // getDiagnostics: the runs made above are counted; getGatewayImpact: an impact level
  await waitFor(async () => Number(await value('Total Executions:')) >= 5, 20000, 'the execution count');
  assert.match(await value('Impact Level:'), /^(LOW|MEDIUM|HIGH|CRITICAL)$/);
  // getModuleLogs: the module's own log lines, filtered by level
  const logRows = async () => ((await probe('tables', W)).find((t) => t.columns.some((c) => c.name === 'Level')) || { rows: [] }).rows;
  await waitFor(async () => (await logRows()).length > 0, 20000, 'log rows');
  // the audit row keeps the script's line break visible (the README picture read 'import statisticsstatistics.me')
  const audit = await waitFor(async () => {
    const r = (await logRows()).find((x) => x.cells[2].includes(marker));
    if (!r) await press(W, 'Refresh');
    return r;
  }, 30000, 'the audit row of the two-line script');
  const shown = `Details=import statistics\\nstatistics.mean([1, 2, 3])  # ${marker}`;
  assert.ok(audit.shown[2].includes(shown), `the log row shows ${JSON.stringify(audit.shown[2])}, not ${JSON.stringify(shown)}`);
  // Time and Level show their header and every value whole (the picture had 'Le...' and 'IN...')
  const cols = ((await probe('tables', W)).find((t) => t.columns.some((c) => c.name === 'Level'))).columns;
  for (const c of cols.filter((x) => x.name !== 'Message')) assert.ok(c.w >= c.need, `the ${c.name} column is ${c.w} px and its text needs ${c.need} px`);
  await press(W, 'Error');
  await waitFor(async () => { const r = await logRows(); return r.every((x) => x.cells[1] === 'ERROR'); }, 10000, 'only ERROR rows');
  await press(W, 'All');
  await waitFor(async () => (await logRows()).some((x) => x.cells[1] === 'INFO'), 10000, 'INFO rows again');
  await press(W, 'Refresh');
  // Environment: getDistributions, getVersions and getPackageCatalog
  await press(W, 'Environment');
  const tables = async () => probe('tables', W);
  const versions = await waitFor(async () => (await tables()).find((t) => t.columns.some((c) => c.name === 'Status') && t.rows.length && t.rows[0].cells[0] !== '—'), 30000, 'the Python versions');
  const byVersion = Object.fromEntries(versions.rows.map((r) => [r.cells[0], r.cells[1]]));
  assert.match(byVersion['3.11'] || '', /default/, JSON.stringify(byVersion));
  assert.match(byVersion['3.12'] || '', /Installed/, JSON.stringify(byVersion));
  const pk = (await tables()).find((t) => t.columns.some((c) => c.name === 'Package'));
  assert.deepEqual(pk.rows.find((r) => r.cells[0] === 'jedi').cells.slice(2, 3), ['Yes']);
  // read-only: no install, uninstall or pool control
  for (const b of ['Install', 'Uninstall', 'Resize']) assert.equal((await find(W, 'AbstractButton', exact(b))).length, 0, `${b} button in the Designer`);
  run('wmctrl', ['-F', '-c', 'Python 3 Diagnostics'], { env: xenv });
  await waitGone(W);
});

test('Project Browser: Python 3 Scripts lists the gateway\'s folders; Refresh finds a script dropped on the gateway (listScripts)', async () => {
  await expandPb('');
  for (const f of ['DzA', 'Fixture', 'Weekly']) await pbHas(f);
  // The browser also reloads itself every 30 s, so Refresh is timed from one of those reloads: a folder dropped now shows when
  // that reload has run (nothing else was clicked), and the next one is 30 s away.
  const seen = async (f) => { try { await expandPb(''); } catch (e) { /* rebuilding */ } return pbRow(f); };
  gwsh(`mkdir -p ${SCRIPTS}/DzTick && echo 'result = 0' > ${SCRIPTS}/DzTick/tick.py`);
  await waitFor(() => seen('DzTick'), 45000, 'the browser\'s own 30 s reload', 250);
  const tick = Date.now();
  gwsh(`mkdir -p ${SCRIPTS}/DzDrop && echo 'result = 5' > ${SCRIPTS}/DzDrop/dropped.py`);
  await sleep(2500);   // the gateway's file watcher
  await pbMenu('', 'Refresh');
  await waitFor(() => seen('DzDrop'), 25000, 'DzDrop in the Project Browser', 250);
  const after = Date.now() - tick;
  assert.ok(after < 20000, `DzDrop showed ${after} ms after the last reload: that was the next 30 s reload, not Refresh`);
  await pbHas('DzDrop/dropped');
});

test('Project Browser: New Script and New Folder on the Python 3 Scripts node create them on the gateway; a name already there is refused (createScript)', async () => {
  await pbMenu('', 'New Script...');
  await fillDialog('New Script', ['dz_new', 'made in the browser']);
  await waitFor(() => disk('dz_new.py'), 20000, 'dz_new.py');
  assert.equal(meta('dz_new.meta.json').description, 'made in the browser');
  await pbHas('dz_new');
  await pbMenu('', 'New Script...');
  await fillDialog('New Script', ['DZ_NEW', '']);
  const d = await dialogText('^Error$');
  assert.match(d.text, /already exists/);
  await closeDialog(d.title);
  await pbMenu('', 'New Folder...');
  await fillDialog('New Folder', ['DzFolder']);
  await waitFor(() => disk('DzFolder/__init__.py'), 20000, 'DzFolder/__init__.py');
  await pbHas('DzFolder');
  await pbMenu('', 'New Folder...');
  await fillDialog('New Folder', ['DzFolder']);
  const d2 = await dialogText('^Error$');
  assert.match(d2.text, /already exists/);
  await closeDialog(d2.title);
});

test('Project Browser: Open Script Console from the Python 3 Scripts node', async () => {
  run('wmctrl', ['-F', '-c', state.consoleTitle], { env: xenv });
  await waitGone(CONSOLE);
  await pbMenu('', 'Open Script Console');
  state.consoleTitle = (await waitWin(CONSOLE)).title;
});

test('Project Browser: folder node New Script, New Folder, Rename Folder and Delete Folder', async () => {
  await pbMenu('DzFolder', 'New Script...');
  await fillDialog('New Script', ['inner', '']);
  await waitFor(() => disk('DzFolder/inner.py'), 20000, 'DzFolder/inner.py');
  await pbMenu('DzFolder', 'New Folder...');
  await fillDialog('New Folder', ['Sub']);
  await waitFor(() => disk('DzFolder/Sub/__init__.py'), 20000, 'DzFolder/Sub/__init__.py');
  assert.equal((await save({ name: 'versioned', folderPath: 'DzFolder', code: 'result = 3', pythonVersion: '3.12' })).json.success, true);
  await pbMenu('', 'Refresh');
  await pbHas('DzFolder/versioned');
  await pbMenu('DzFolder', 'Rename Folder...');
  await fillDialog('Rename Folder', ['DzRenamed']);
  await waitFor(() => disk('DzRenamed/inner.py') && disk('DzRenamed/Sub/__init__.py') && disk('DzRenamed/versioned.py'), 30000, 'the folder renamed on the gateway');
  assert.equal(gwsh(`ls ${SCRIPTS}/DzFolder 2>/dev/null`), '', 'nothing left in the old folder');
  assert.equal(meta('DzRenamed/versioned.meta.json').pythonVersion, '3.12');
  // a case-only rename leaves one folder, in the new case
  await pbHas('DzRenamed');
  await pbMenu('DzRenamed', 'Rename Folder...');
  await fillDialog('Rename Folder', ['dzrenamed']);
  await waitFor(() => disk('dzrenamed/inner.py'), 30000, 'the case-only rename');
  assert.deepEqual(gwsh(`ls ${SCRIPTS}`).split('\n').filter((f) => /^dzrenamed$/i.test(f)), ['dzrenamed']);
  // onto a folder whose scripts would clash: refused, nothing moved
  assert.equal((await save({ name: 'inner', folderPath: 'DzOther', code: 'result = "other"' })).json.success, true);
  await pbMenu('', 'Refresh');
  await pbMenu('dzrenamed', 'Rename Folder...');
  await fillDialog('Rename Folder', ['DzOther']);
  const d = await dialogText('^(Error|Rename Folder)$');
  assert.match(d.text, /DzOther\/inner/);
  await closeDialog(d.title);
  assert.equal(disk('dzrenamed/inner.py').length > 0, true); assert.equal(disk('DzOther/inner.py'), 'result = "other"');
  await pbHas('dzrenamed');
  await pbMenu('dzrenamed', 'Delete Folder');
  await closeDialog((await waitWin('^Confirm Delete')).title, 'Yes');
  await waitFor(() => gwsh(`ls -d ${SCRIPTS}/dzrenamed 2>/dev/null`) === '', 30000, 'the folder deleted');
  assert.equal(disk('DzOther/inner.py'), 'result = "other"');
});

test('Project Browser: script node Open in Script Console, Rename, Copy Name, Export as .py and Delete (loadScript, saveScript, deleteScript)', async () => {
  gwsh(`rm -rf ${SCRIPTS}/DzPb`);
  assert.equal((await save({ name: 'pb_script', folderPath: 'DzPb', code: 'result = "pb"', description: 'd', pythonVersion: '3.12' })).json.success, true);
  await pbMenu('', 'Refresh');
  await pbMenu('DzPb/pb_script', 'Open in Script Console');
  state.consoleTitle = (await waitWin(CONSOLE)).title;
  await waitFor(async () => (await scriptBar()) === 'Script: DzPb/pb_script', 20000, 'the Console to open DzPb/pb_script');
  assert.equal(await editor(), 'result = "pb"');
  // Copy Name puts the name on the clipboard
  activate(state.main);
  await pbMenu('DzPb/pb_script', 'Copy Name');
  await waitFor(() => run('xclip', ['-o', '-selection', 'clipboard'], { env: xenv, allowFail: true }) === 'pb_script', 5000, 'the name on the clipboard');
  // Export writes the code to the file chosen
  await pbMenu('DzPb/pb_script', 'Export as .py...');
  const fc = await waitWin('^Save$', 20000);
  await sleep(1000);
  // the file name box is the chooser's lowest text field
  const name = (await find(exact(fc.title), 'JTextField')).filter((f) => f.showing).sort((a, b) => b.y - a.y)[0];
  const typed = async () => (await find(exact(fc.title), 'JTextField')).some((f) => f.text === '/tmp/dzhome/pb_export.py');
  // the chooser fills in its own name as it finishes opening: typed again if that overwrote the path
  for (let i = 0; i < 3 && !(await typed()); i++) {
    await tap(name); key('ctrl+a'); type('/tmp/dzhome/pb_export.py');
    await sleep(800);
  }
  assert.ok(await typed(), 'the path is in the file name box');
  key('Return');
  await waitFor(() => run('docker', ['exec', C, 'cat', '/tmp/dzhome/pb_export.py'], { allowFail: true }) === 'result = "pb"', 10000, 'the exported file');
  // Rename keeps the code, description and Python; the Console's open copy then refuses to save over the old name
  await pbMenu('DzPb/pb_script', 'Rename...');
  await fillDialog('Rename Script', ['pb_renamed']);
  await waitFor(() => disk('DzPb/pb_renamed.py'), 20000, 'the renamed file');
  assert.equal(disk('DzPb/pb_script.py'), null);
  const m = meta('DzPb/pb_renamed.meta.json');
  assert.equal(m.pythonVersion, '3.12'); assert.equal(m.description, 'd');
  await consoleOpen();
  await setCode('result = "stale"');
  await press(CONSOLE, 'Save');
  const d = await dialogText('^(Error|Save Script)$');
  assert.match(d.text, /no longer there/);
  await closeDialog(d.title);
  assert.equal(disk('DzPb/pb_script.py'), null, 'the old name did not come back');
  // a rename onto a name already in the folder is refused
  assert.equal((await save({ name: 'taken', folderPath: 'DzPb', code: 'result = "taken"' })).json.success, true);
  await pbMenu('', 'Refresh');
  await pbMenu('DzPb/pb_renamed', 'Rename...');
  await fillDialog('Rename Script', ['taken']);
  const d2 = await dialogText('^Rename Script$');
  assert.match(d2.text, /already exists/);
  await closeDialog(d2.title);
  assert.equal(disk('DzPb/taken.py'), 'result = "taken"'); assert.equal(disk('DzPb/pb_renamed.py'), 'result = "pb"');
  // Delete asks, then removes only that script
  await pbMenu('DzPb/pb_renamed', 'Delete');
  await closeDialog((await waitWin('^Confirm Delete$')).title, 'Yes');
  await waitFor(() => disk('DzPb/pb_renamed.py') === null, 20000, 'the script deleted');
  assert.equal(disk('DzPb/taken.py'), 'result = "taken"');
  await pbHas('DzPb/pb_renamed', false);
});

test('Ignition Script Console: system.python3.exec, eval, callModule and callScript run on the gateway from the Designer (scriptingCall)', async () => {
  await menu('Tools', '^Script Console$');
  const W = '^Script Console$';
  await waitWin(W);
  // the Designer places this window from its last session, which may be off this screen: brought on, as a person would
  run('wmctrl', ['-F', '-r', 'Script Console', '-e', '0,200,150,1024,600'], { env: xenv, allowFail: true });
  await waitFor(async () => (await hasWin(W)).x >= 0, 10000, 'the Script Console window on screen');
  await sleep(800);
  const buf = await waitFor(async () => (await find(W, 'RSyntaxTextArea')).find((x) => x.showing), 10000, 'the multiline buffer');
  await tap(buf); key('ctrl+a', 'BackSpace');
  type('print system.python3.exec("result = 6 * 7"), system.python3.eval("6 * 7"), system.python3.callModule("math", "sqrt", [1764]), system.python3.callScript("Fixture/add", [20, 22])');
  await press(W, 'Execute');
  const out = await waitFor(async () => { const t = (await find(W, 'JTextPane'))[0].text; return /\n42[^\n]*42[^\n]*42[^\n]*42/.test(t) && t; }, 30000, 'the four results');
  // a Python int is an int in the Designer as in gateway scope (exec, eval, callScript: 42), a float a float (sqrt: 42.0)
  assert.match(out, /\n42 42 42\.0 42\n/);
  run('wmctrl', ['-F', '-c', 'Script Console'], { env: xenv, allowFail: true });
});

module.exports = EXPORTS;
