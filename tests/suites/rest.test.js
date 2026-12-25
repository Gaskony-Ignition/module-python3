// Every REST route on a real gateway: what an unauthenticated caller gets, what a logged-in
// administrator gets, and the routes that no longer exist. The administrator is the gateway's
// own `admin` user logged in through the real login page; calls are made from that browser session.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, bare, API, AUTH } = require('../lib/gateway');

const NETWORK = !!process.env.PY3_RIG_PROXY || process.env.PY3_RIG_NETWORK === '1';
const needNet = { skip: NETWORK ? false : 'needs outbound network (set PY3_RIG_PROXY, or PY3_RIG_NETWORK=1 when containers have internet)' };

let browser; let page; let hdrs;
const call = (m, p, b) => pageFetch(page, m, API + p, b, hdrs);

test.before(async () => {
  browser = await chromium.launch();
  ({ page } = await login(browser, env.url, env.password));
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'rest-suite' });
  assert.equal(s.status, 200, s.text);
  hdrs = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
});
test.after(async () => { await browser.close(); });

test('POST /auth/session issues a token to the administrator', async () => {
  const r = await pageFetch(page, 'POST', AUTH, { client_id: 'x' });
  assert.equal(r.status, 200);
  assert.equal(r.json.success, true);
  assert.ok(r.json.token && r.json.api_token && r.json.expires_in > 0);
  assert.equal(r.json.security_mode, 'DESIGNER_ADMIN');
});

test('every route refuses a caller with no credentials', async () => {
  const gets = ['version', 'pool-stats', 'health', 'status', 'versions', 'diagnostics', 'metrics', 'gateway-impact', 'metrics/script-metrics',
    'monitoring/metrics', 'logs', 'scripts/list', 'scripts/available', 'scripts/load/x', 'packages/catalog', 'packages/status',
    'packages/search-pypi?q=x', 'packages/pypi-info/x', 'distributions', 'example'];
  const posts = ['exec', 'eval', 'call-module', 'call-script', 'check-syntax', 'completions', 'pool-size', 'scripts/save', 'scripts/delete/x',
    'packages/install/x', 'packages/uninstall/x', 'packages/verify', 'distributions/install', 'distributions/uninstall'];
  for (const p of gets) { const r = await bare(env.url, 'GET', API + '/' + p); assert.ok([401, 403].includes(r.status), `GET ${p} -> ${r.status}`); }
  for (const p of posts) { const r = await bare(env.url, 'POST', API + '/' + p, { code: 'result=1' }); assert.ok([401, 403].includes(r.status), `POST ${p} -> ${r.status}`); }
  const a = await bare(env.url, 'POST', AUTH, { client_id: 'x' });
  assert.ok([401, 403].includes(a.status), `auth/session -> ${a.status}`);
});

test('the old admin key and its header open nothing', async () => {
  for (const h of [{ 'X-Python3-Admin-Key': 'x'.repeat(70) }, { Authorization: 'Bearer ' + 'aB3$'.repeat(20) }]) {
    const r = await bare(env.url, 'POST', API + '/exec', { code: 'result = 1' }, h);
    assert.ok([401, 403].includes(r.status) || r.json?.success === false, `${JSON.stringify(h).slice(0, 30)} -> ${r.status} ${r.text}`);
  }
});

test('the removed routes and the standalone page are gone', async () => {
  for (const p of ['monitoring/prometheus', 'metrics/historical', 'metrics/alerts', 'monitoring/circuit-breaker', 'monitoring/alerts', 'shell-exec']) {
    const r = await call('GET', '/' + p);
    assert.equal(r.status, 404, `${p} -> ${r.status}`);
  }
  const page404 = await bare(env.url, 'GET', '/res/python3integration/standalone.html');
  assert.equal(page404.status, 404);
});

test('GET /version, /pool-stats, /health, /status report a running Python', async () => {
  let r = await call('GET', '/version');
  assert.equal(r.json.available, true); assert.match(r.json.pythonVersion, /^3\.\d+/);
  assert.match(r.json.moduleVersion, /^5\./);
  r = await call('GET', '/pool-stats');
  assert.ok(r.json.poolSize >= 1 && r.json.healthy >= 1, r.text);
  r = await call('GET', '/health');
  assert.equal(r.json.healthy, true);
  r = await call('GET', '/status');
  assert.equal(r.json.state, 'ready'); assert.equal(r.json.pythonFound, 'true' === String(r.json.pythonFound) || r.json.pythonFound === true);
  assert.ok(r.json.pythonPath && r.json.source, r.text);
});

test('GET /versions, /diagnostics, /metrics, /gateway-impact, /metrics/script-metrics, /monitoring/metrics, /logs answer', async () => {
  let r = await call('GET', '/versions'); assert.ok(r.json.versions.includes(r.json.default), r.text);
  r = await call('GET', '/diagnostics'); assert.equal(r.status, 200); assert.ok(r.json && typeof r.json === 'object');
  r = await call('GET', '/metrics'); assert.equal(r.status, 200); assert.ok(r.json.success !== false, r.text);
  r = await call('GET', '/gateway-impact'); assert.equal(r.status, 200); assert.ok(r.json.success !== false, r.text);
  r = await call('GET', '/metrics/script-metrics'); assert.equal(r.json.success, true);
  r = await call('GET', '/monitoring/metrics'); assert.equal(r.json.success, true); assert.ok('totalExecutions' in r.json);
  r = await call('GET', '/logs'); assert.equal(r.status, 200); assert.ok(r.json.success !== false, r.text);
});

test('POST /exec runs code, returns the result, the printed output and variables; reports errors', async () => {
  let r = await call('POST', '/exec', { code: "print('hi')\nresult = 6*7" });
  assert.equal(r.json.success, true); assert.equal(r.json.result, '42'); assert.match(r.json.output, /hi/);
  r = await call('POST', '/exec', { code: 'result = n + 1', variables: { n: 4 } });
  assert.equal(r.json.result, '5');
  // ints stay ints across the bridge, floats stay floats, and a dict reads as JSON (it was "{days=30.0, ratio=0.5}")
  r = await call('POST', '/exec', { code: "result = {'days': 30, 'ratio': 0.5, 'big': 2**40}" });
  assert.equal(r.json.result, '{"days":30,"ratio":0.5,"big":1099511627776}', r.text);
  r = await call('POST', '/exec', { code: 'x = ' });
  assert.equal(r.json.success, false); assert.match(r.json.error, /SyntaxError/);
  r = await call('POST', '/exec', { code: '' });
  assert.equal(r.json.success, false);
});

test('POST /eval, /call-module, /check-syntax, /completions, GET /example', async () => {
  let r = await call('POST', '/eval', { expression: 'a*2', variables: { a: 21 } }); assert.match(r.json.result, /^42/);
  r = await call('POST', '/eval', { expression: '' }); assert.equal(r.json.success, false);
  r = await call('POST', '/call-module', { module: 'math', function: 'sqrt', args: [16] }); assert.match(r.json.result, /^4/);
  r = await call('POST', '/call-module', { module: 'math', function: 'nope', args: [] }); assert.equal(r.json.success, false);
  r = await call('POST', '/check-syntax', { code: 'def f(:\n  pass' }); assert.ok(r.json.errors.length >= 1 && r.json.errors[0].line === 1, r.text);
  r = await call('POST', '/check-syntax', { code: 'x = 1' }); assert.deepEqual(r.json.errors, []);
  // Jedi is installed in the background after start; wait for it
  const texts = await env.waitFor(async () => {
    const c = await call('POST', '/completions', { code: 'import os\nos.pa', line: 2, column: 5 });
    const t = (c.json.completions || []).map((x) => x.text);
    return t.includes('path') ? t : null;
  }, 'completions offering os.path', 120);
  assert.ok(texts.includes('path'));
  r = await call('GET', '/example'); assert.equal(r.json.success, true); assert.match(r.json.result, /Python 3 is working/);
});

test('scripts: save, list, load, available, call-script, delete', async () => {
  const name = 'rest_suite_script';
  let r = await call('POST', '/scripts/save', { name, code: 'result = args[0] * kwargs["k"]', description: 'rest suite', folderPath: 'RestSuite/Sub', pythonVersion: '3.11' });
  assert.equal(r.json.success, true, r.text); assert.equal(r.json.script.folderPath, 'RestSuite/Sub');
  const file = env.exec('find /usr/local/bin/ignition/data/python3-integration/scripts -name "rest_suite_script*"').out;
  assert.match(file, /RestSuite\/Sub\/rest_suite_script\.py/); assert.match(file, /rest_suite_script\.meta\.json/);
  assert.match(env.readFile('/usr/local/bin/ignition/data/python3-integration/scripts/RestSuite/Sub/rest_suite_script.py'), /args\[0\]/);
  r = await call('GET', '/scripts/list');
  const listed = r.json.scripts.find((s) => s.name === name);
  assert.ok(listed && listed.folderPath === 'RestSuite/Sub' && listed.pythonVersion === '3.11', r.text);
  r = await call('GET', '/scripts/load/' + name);
  assert.equal(r.json.script.code, 'result = args[0] * kwargs["k"]'); assert.equal(r.json.script.description, 'rest suite');
  r = await call('GET', '/scripts/available'); assert.ok(JSON.stringify(r.json).includes(name), r.text);
  r = await call('POST', '/call-script', { scriptPath: 'RestSuite/Sub/' + name, args: [6], kwargs: { k: 7 } });
  assert.equal(r.json.success, true, r.text); assert.match(r.json.result, /^42/);
  r = await call('POST', '/call-script', { scriptPath: 'RestSuite/Sub/' + name, args: [6], kwargs: { k: 7 }, version: '2.7' });
  assert.equal(r.json.success, false); assert.match(r.json.error, /2\.7/);
  r = await call('POST', '/call-script', { scriptPath: '' }); assert.equal(r.json.success, false);
  r = await call('POST', '/scripts/delete/' + name, {});
  assert.equal(r.json.success, true, r.text);
  assert.equal(env.exec('ls /usr/local/bin/ignition/data/python3-integration/scripts/RestSuite/Sub/').out.includes('rest_suite_script'), false);
  r = await call('POST', '/scripts/delete/' + name, {}); assert.equal(r.json.success, false);
});

test('re-saving a script without naming a Python keeps the Python saved with it', async () => {
  const name = 'rest_keep_python';
  let r = await call('POST', '/scripts/save', { name, code: 'result = 1', pythonVersion: '3.11', description: 'kept', folderPath: 'Keep' });
  assert.equal(r.json.success, true, r.text);
  r = await call('POST', '/scripts/save', { name, code: 'result = 2', description: 'kept', folderPath: 'Keep' });
  assert.equal(r.json.success, true, r.text);
  r = await call('GET', '/scripts/list');
  assert.equal(r.json.scripts.find((x) => x.name === name).pythonVersion, '3.11', 'the saved Python survives a save that does not mention it');
  await call('POST', '/scripts/delete/' + name, {});
});

test('POST /pool-size resizes the pool and refuses out-of-range sizes', async () => {
  let r = await call('POST', '/pool-size', { size: 2 });
  assert.equal(r.json.success, true, r.text);
  const stats = await env.waitFor(async () => { const s = await call('GET', '/pool-stats'); return s.json.poolSize === 2 ? s.json : null; }, 'pool size 2');
  assert.equal(stats.poolSize, 2);
  r = await call('POST', '/pool-size', { size: 3 }); assert.equal(r.json.success, true);
  r = await call('POST', '/pool-size', { size: 9999 }); assert.equal(r.status, 400);
  r = await call('POST', '/pool-size', {}); assert.equal(r.status, 400);
});

test('packages: catalog, status, install, verify, uninstall (bundled wheels, no network)', async () => {
  let r = await call('GET', '/packages/catalog');
  assert.ok(r.json.packages && Object.keys(r.json.packages).length >= 2, r.text);
  const name = Object.keys(r.json.packages).find((k) => k !== 'jedi');
  r = await call('POST', '/packages/install/' + name, {});
  assert.equal(r.json.success, true, r.text);
  r = await call('GET', '/packages/status');
  assert.ok(r.json.installed.includes(name), r.text);
  r = await call('POST', '/packages/verify', {});
  assert.equal(r.json.success, true);
  // really importable in the pool
  const catalog = (await call('GET', '/packages/catalog')).json.packages[name];
  const imp = await call('POST', '/exec', { code: `import ${catalog.importName}\nresult = ${catalog.importName}.__name__` });
  assert.equal(imp.json.success, true, imp.text);
  r = await call('POST', '/packages/uninstall/' + name, {});
  assert.equal(r.json.success, true, r.text);
  r = await call('GET', '/packages/status');
  assert.ok(!r.json.installed.includes(name), r.text);
});

test('GET /packages/search-pypi finds packages by name and /packages/pypi-info describes one', needNet, async () => {
  // the first search starts the one-off download of PyPI's project list in the background and says so
  let r = await env.waitFor(async () => { const x = await call('GET', '/packages/search-pypi?q=requests'); return x.json && x.json.count > 0 ? x : null; }, 'PyPI search results', 180);
  assert.equal(r.json.success, true, r.text);
  assert.ok(r.json.count >= 5, r.text);
  assert.equal(r.json.results[0].name.toLowerCase(), 'requests');
  assert.match(r.json.results[0].version, /^\d/); assert.ok(r.json.results[0].summary.length > 0);
  r = await call('GET', '/packages/search-pypi?q=zzzz-no-such-package-qqqq'); assert.equal(r.json.count, 0);
  r = await call('GET', '/packages/search-pypi?q='); assert.equal(r.json.count, 0);
  r = await call('GET', '/packages/pypi-info/requests');
  assert.equal(r.json.success, true); assert.ok(r.json.package.versions.length > 10);
  r = await call('GET', '/packages/pypi-info/zzzz-no-such-package-qqqq'); assert.equal(r.json.success, false);
});

test('a package that one of two Pythons refuses is reported as installed into 1 of 2, naming the other', needNet, async () => {
  let r;
  try {
  r = await call('POST', '/distributions/install', { version: '3.12' });
  assert.equal(r.json.success, true, r.text);
  // make the second Python refuse pip: take its pip away
  const prefix = r.json.pythonPath.replace(/\/bin\/python3[^/]*$/, '');
  env.exec(`rm -rf ${prefix}/lib/python3.12/site-packages/pip`, 'root');
  r = await call('POST', '/packages/install/six', {});
  assert.equal(r.json.success, true, r.text);
  assert.match(r.json.message, /into 1 of 2 Python/, r.text);
  assert.match(r.json.message, /could NOT be installed into: .*python3\.12/s, r.text);
  await call('POST', '/packages/uninstall/six', {});
  r = await call('POST', '/distributions/uninstall', { version: '3.12' });
  assert.equal(r.json.success, true, r.text);
  } finally {
    // leave the gateway as found even when an assertion above fails
    await call('POST', '/packages/uninstall/six', {});
    await call('POST', '/distributions/uninstall', { version: '3.12' });
  }
});

test('GET /distributions lists the supported CPython lines for this platform', async () => {
  const r = await call('GET', '/distributions');
  assert.equal(r.status, 200, r.text);
  const text = JSON.stringify(r.json);
  for (const v of ['3.11', '3.12', '3.13', '3.14']) assert.ok(text.includes(`"${v}"`), `${v} listed`);
  for (const v of ['3.9', '3.10']) assert.ok(!text.includes(`"${v}"`), `${v} (end of life) not listed`);
});

test('distributions: installing 3.12 starts its pool at once, scripts can pick it, uninstalling stops it', needNet, async () => {
  let r = await call('POST', '/distributions/install', { version: '3.12' });
  assert.equal(r.json.success, true, r.text); assert.equal(r.json.poolStarted, true, r.text);
  assert.match(r.json.message, /ready to use/);
  r = await call('GET', '/versions'); assert.ok(r.json.versions.includes('3.12'), r.text);
  r = await call('POST', '/exec', { code: 'import sys\nresult = sys.version_info.minor', version: '3.12' });
  assert.match(r.json.result, /^12/, r.text);
  await call('POST', '/scripts/save', { name: 'rest_v312', code: 'import sys\nresult = sys.version_info.minor', pythonVersion: '3.12' });
  r = await call('POST', '/call-script', { scriptPath: 'rest_v312' });
  assert.match(r.json.result, /^12/, 'the script runs on the Python saved with it: ' + r.text);
  r = await call('POST', '/call-script', { scriptPath: 'rest_v312', version: '3.11' });
  assert.match(r.json.result, /^11/, 'an explicit version wins: ' + r.text);
  await call('POST', '/scripts/delete/rest_v312', {});
  r = await call('POST', '/distributions/uninstall', { version: '3.12' });
  assert.equal(r.json.success, true, r.text); assert.doesNotMatch(r.json.message, /restart/i);
  r = await call('GET', '/versions'); assert.ok(!r.json.versions.includes('3.12'), r.text);
  r = await call('POST', '/exec', { code: 'result = 1', version: '3.12' });
  assert.equal(r.json.success, false, 'no silent fallback to the default: ' + r.text);
  r = await call('POST', '/distributions/uninstall', { version: '3.11' });
  assert.equal(r.json.success, false, 'the default version cannot be uninstalled: ' + r.text);
});

// The rig runs with -Dignition.python3.max.cpu.seconds=3. A warm process used to die once its cumulative CPU
// reached the limit (RLIMIT_CPU was set once at start), however short each execution was.
const burn = (seconds) => `import time\nt = time.process_time()\nwhile time.process_time() - t < ${seconds}:\n    pass\nresult = 'done'`;

test('the CPU limit applies to each execution, not to a process for its whole life', async () => {
  const before = (await call('GET', '/pool-stats')).json;
  for (let i = 0; i < 12; i++) {   // 12 x ~1 s of CPU across 3 processes: 4 s each, over the 3 s limit if it were cumulative
    const r = await call('POST', '/exec', { code: burn(1) });
    assert.equal(r.json.success, true, `execution ${i + 1}: ${r.text}`);
  }
  const after = (await call('GET', '/pool-stats')).json;
  assert.equal(after.healthy, before.healthy, 'no worker was killed');
});

test('one execution that exceeds the CPU limit is stopped within seconds, says why, and the pool carries on', async () => {
  const t0 = Date.now();
  const r = await call('POST', '/exec', { code: burn(10) });   // the rig's limit is 3 s; the read timeout is 30 s
  const took = Date.now() - t0;
  assert.equal(r.json.success, false, r.text);
  assert.ok(took < 6000, `stopped by the CPU limit after ${took} ms, not by running to its end`);
  assert.match(r.json.error, /CPU limit of 3 s/, r.text);
  assert.match(r.json.error, /ignition\.python3\.max\.cpu\.seconds/, r.text);
  const ok = await env.waitFor(async () => { const x = await call('POST', '/exec', { code: 'result = 1' }); return x.json.success ? x : null; }, 'pool serving again', 60);
  assert.match(ok.json.result, /^1/);
});

// A script is identified by its folder and its name. These run on a real gateway through the REST routes the page uses.
test('scripts: __init__ in two folders, the same name in two folders, case-only clashes, moves, renames and deletes', async () => {
  const save = (b) => call('POST', '/scripts/save', { description: '', ...b });
  const code = async (folder, name) => { const r = await call('GET', `/scripts/load/${name}?folder=${encodeURIComponent(folder)}`); return r.json.script && r.json.script.code; };
  const SCRIPTS_DIR = '/usr/local/bin/ignition/data/python3-integration/scripts';
  const onDisk = (rel) => env.readFile(`${SCRIPTS_DIR}/${rel}`);
  // two folders, each with its own __init__ (the Designer's New Folder makes one in each)
  assert.equal((await save({ name: '__init__', code: 'result = "A"', folderPath: 'IdA' })).json.success, true);
  assert.equal((await save({ name: '__init__', code: 'result = "B"', folderPath: 'IdB' })).json.success, true);
  assert.match(onDisk('IdA/__init__.py'), /"A"/); assert.match(onDisk('IdB/__init__.py'), /"B"/);
  // the same name in two folders, one of them with different case
  assert.equal((await save({ name: 'Report', code: 'result = 1', folderPath: 'IdDaily' })).json.success, true);
  assert.equal((await save({ name: 'report', code: 'result = 2', folderPath: 'IdWeekly' })).json.success, true);
  assert.equal(await code('IdDaily', 'Report'), 'result = 1'); assert.equal(await code('IdWeekly', 'report'), 'result = 2');
  assert.ok(onDisk('IdDaily/Report.py') && onDisk('IdWeekly/report.py'), 'both files still exist');
  // a name differing only by case in the SAME folder is refused with 409 and a plain message; the original is untouched
  let r = await save({ name: 'REPORT', code: 'result = 99', folderPath: 'IdDaily' });
  assert.equal(r.status, 409, r.text); assert.match(r.json.error, /'Report' already exists in folder 'IdDaily'.*not case-sensitive/s);
  assert.equal(await code('IdDaily', 'Report'), 'result = 1');
  // a bare name found in two folders is ambiguous for load and delete (409) until the folder is given
  r = await call('GET', '/scripts/load/Report'); assert.equal(r.status, 409, r.text); assert.match(r.json.error, /Folder\/Name/);
  r = await call('POST', '/scripts/delete/Report', {}); assert.equal(r.status, 409, r.text);
  assert.ok(onDisk('IdDaily/Report.py'), 'a refused delete removed nothing');
  // a case-only rename names its source: report -> Report keeps one script, with the new case on disk
  r = await save({ name: 'CaseOnly', code: 'result = 1', folderPath: 'IdCase' });
  assert.equal(r.json.success, true, r.text);
  r = await save({ name: 'caseonly', code: 'result = 1', folderPath: 'IdCase' });
  assert.equal(r.status, 409, r.text);      // no previousPath: refused, as above
  assert.match(r.json.error, /rename it from its previous name/);
  r = await save({ name: 'caseonly', code: 'result = 1', folderPath: 'IdCase', previousPath: 'IdCase/CaseOnly' });
  assert.equal(r.json.success, true, r.text);
  const caseFiles = env.exec('ls /usr/local/bin/ignition/data/python3-integration/scripts/IdCase').out.split('\n').filter(Boolean).sort();
  assert.deepEqual(caseFiles, ['caseonly.meta.json', 'caseonly.py']);
  assert.equal(await code('IdCase', 'caseonly'), 'result = 1');
  await call('POST', '/scripts/delete/caseonly?folder=IdCase', {});
  // a refused request is a 400, not a 200 that hides it
  r = await call('POST', '/scripts/save', { name: 'empty_code', code: '' });
  assert.equal(r.status, 400, r.text); assert.equal(r.json.success, false); assert.match(r.json.error, /empty/i);
  // two files in one folder that differ only by case: both are named in the Diagnostics warning
  env.exec('mkdir -p /usr/local/bin/ignition/data/python3-integration/scripts/IdTwin && cd /usr/local/bin/ignition/data/python3-integration/scripts/IdTwin && echo "result = 1" > Twin.py && echo "result = 2" > twin.py', 'ignition');
  r = await env.waitFor(async () => { const d = await call('GET', '/diagnostics'); return (d.json.scriptWarnings || []).length ? d : null; }, 'the case-collision warning');
  assert.ok(r.json.scriptWarnings.some((w) => /IdTwin\/Twin\.py/.test(w) && /IdTwin\/twin\.py/.test(w)), r.text);
  env.exec('rm -rf /usr/local/bin/ignition/data/python3-integration/scripts/IdTwin');
  r = await env.waitFor(async () => { const d = await call('GET', '/diagnostics'); return (d.json.scriptWarnings || []).length === 0 ? d : null; }, 'the warning to clear');
  // create-only: an existing script (any case) is refused with 409 and keeps its code; a free name is created
  assert.equal((await save({ name: 'Keeper', code: 'result = "precious"', folderPath: 'IdCreate' })).json.success, true);
  r = await save({ name: 'keeper', code: 'result = "wiped"', folderPath: 'idcreate', createOnly: true });
  assert.equal(r.status, 409, r.text); assert.match(r.json.error, /already exists/);
  r = await save({ name: 'Keeper', code: 'result = "wiped"', folderPath: 'IdCreate', createOnly: true });
  assert.equal(r.status, 409, r.text);
  assert.equal(await code('IdCreate', 'Keeper'), 'result = "precious"');
  assert.equal((await save({ name: 'Second', code: 'result = 2', folderPath: 'IdCreate', createOnly: true })).json.success, true);
  // a folder renamed only in case moves; it is not duplicated next to the old one (Linux file system is case-sensitive)
  r = await save({ name: 'Keeper', code: 'result = "precious"', folderPath: 'idcreate', previousPath: 'IdCreate/Keeper' });
  assert.equal(r.json.success, true, r.text);
  r = await save({ name: 'Second', code: 'result = 2', folderPath: 'idcreate', previousPath: 'IdCreate/Second' });
  assert.equal(r.json.success, true, r.text);
  assert.deepEqual(env.exec(`ls ${SCRIPTS_DIR}`).out.split('\n').filter((f) => /^idcreate$/i.test(f)), ['idcreate']);
  assert.equal(await code('idcreate', 'Keeper'), 'result = "precious"');
  // a plain save that names the folder in another case goes to the folder that is there
  assert.equal((await save({ name: 'Third', code: 'result = 3', folderPath: 'IDCREATE' })).json.success, true);
  assert.deepEqual(env.exec(`ls ${SCRIPTS_DIR}`).out.split('\n').filter((f) => /^idcreate$/i.test(f)), ['idcreate']);
  for (const n of ['Keeper', 'Second', 'Third']) await call('POST', `/scripts/delete/${n}?folder=idcreate`, {});
  // a save that names the version it started from is refused when someone else saved since, or the script is gone
  assert.equal((await save({ name: 'Shared', code: 'result = 1', folderPath: 'IdHash' })).json.success, true);
  r = await call('GET', '/scripts/load/Shared?folder=IdHash'); const h1 = r.json.script.hash;
  assert.match(h1, /^[0-9a-f]{64}$/);
  r = await save({ name: 'Shared', code: 'result = "theirs"', folderPath: 'IdHash', expectedHash: h1 });
  assert.equal(r.json.success, true, r.text); const h2 = r.json.script.hash; assert.notEqual(h1, h2);
  r = await save({ name: 'Shared', code: 'result = "mine"', folderPath: 'IdHash', expectedHash: h1 });
  assert.equal(r.status, 409, r.text); assert.match(r.json.error, /changed by someone else/);
  assert.equal(await code('IdHash', 'Shared'), 'result = "theirs"');
  r = await save({ name: 'Shared', code: 'result = "mine"', folderPath: 'IdHash', expectedHash: h2 });
  assert.equal(r.json.success, true, r.text);
  await call('POST', '/scripts/delete/Shared?folder=IdHash', {});
  r = await save({ name: 'Shared', code: 'result = "back"', folderPath: 'IdHash', expectedHash: h2 });
  assert.equal(r.status, 409, r.text); assert.match(r.json.error, /no longer there/);
  assert.equal(onDisk('IdHash/Shared.py'), null, 'a deleted script does not come back');
  // words such as create or select are ordinary names; only names that cannot be a file are refused
  for (const n of ['create_report', 'update_tags', 'Select', 'Delete Old Rows']) {
    r = await save({ name: n, code: 'result = 1', folderPath: 'Select/DropZone' });
    assert.equal(r.json.success, true, `${n}: ${r.text}`);
    assert.equal(await code('Select/DropZone', n), 'result = 1', `${n} is saved`);
  }
  env.exec(`rm -rf ${SCRIPTS_DIR}/Select`);
  for (const [n, f] of [['..', ''], ['a..b', ''], ['CON', ''], ['trail ', ''], ['ok', 'a/../b'], ['ok', 'a//b'], ['ok', 'NUL']]) {
    r = await save({ name: n, code: 'result = 1', folderPath: f });
    assert.equal(r.status, 400, `${JSON.stringify([n, f])} -> ${r.status} ${r.text}`);
  }
  // a move happens only when the caller names the script being moved
  r = await save({ name: 'Report', code: 'result = 1', folderPath: 'IdMoved', previousPath: 'IdDaily/Report' });
  assert.equal(r.json.success, true, r.text);
  assert.equal(onDisk('IdDaily/Report.py'), null, 'moved away'); assert.ok(onDisk('IdMoved/Report.py'));
  assert.ok(onDisk('IdWeekly/report.py'), 'the same name in another folder was not touched');
  assert.ok(onDisk('IdA/__init__.py') && onDisk('IdB/__init__.py'), 'neither __init__ was touched');
  // a move onto an existing script is refused and loses nothing
  r = await save({ name: 'report', code: 'x', folderPath: 'IdWeekly', previousPath: 'IdMoved/Report' });
  assert.equal(r.status, 409, r.text); assert.ok(onDisk('IdMoved/Report.py') && onDisk('IdWeekly/report.py'));
  // rename names its source; the same name elsewhere stays
  r = await save({ name: 'Renamed', code: 'result = 1', folderPath: 'IdMoved', previousPath: 'IdMoved/Report' });
  assert.equal(r.json.success, true, r.text); assert.equal(onDisk('IdMoved/Report.py'), null); assert.ok(onDisk('IdMoved/Renamed.py') && onDisk('IdWeekly/report.py'));
  // delete with a folder removes exactly that script
  r = await call('POST', '/scripts/delete/__init__?folder=IdA', {}); assert.equal(r.json.success, true, r.text);
  assert.equal(onDisk('IdA/__init__.py'), null); assert.ok(onDisk('IdB/__init__.py'));
  for (const [f, n] of [['IdB', '__init__'], ['IdWeekly', 'report'], ['IdMoved', 'Renamed']]) await call('POST', `/scripts/delete/${n}?folder=${f}`, {});
});

// Review 7: N17, N18, N21, N22 and N23, on the real gateway through the routes the page and the Designer use.
test('scripts: a case-only folder rename carries the folder\'s other files; a save after a case rename says it was renamed; the stamp covers the description; "*" overwrites only what is there', async () => {
  const SCRIPTS_DIR = '/usr/local/bin/ignition/data/python3-integration/scripts';
  const save = (b) => call('POST', '/scripts/save', { description: '', ...b });
  const load = async (folder, name) => (await call('GET', `/scripts/load/${name}?folder=${encodeURIComponent(folder)}`)).json.script;
  const ls = (rel) => env.exec(`ls -A ${SCRIPTS_DIR}/${rel}`).out.split('\n').filter(Boolean).sort();
  // N17: RvBeta holds a script and a README; renamed to rvbeta, the README goes with it and no RvBeta is left
  assert.equal((await save({ name: 'x', code: 'result = 1', folderPath: 'RvBeta' })).json.success, true);
  env.exec(`echo notes > ${SCRIPTS_DIR}/RvBeta/README.txt`);
  let r = await save({ name: 'x', code: 'result = 1', folderPath: 'rvbeta', previousPath: 'RvBeta/x' });
  assert.equal(r.json.success, true, r.text);
  assert.deepEqual(ls('').filter((f) => /^rvbeta$/i.test(f)), ['rvbeta'], 'one folder, in the new case');
  assert.deepEqual(ls('rvbeta'), ['README.txt', 'x.meta.json', 'x.py']);
  env.exec(`rm -rf ${SCRIPTS_DIR}/rvbeta`);
  // N21: an editor holds Q1/report; someone renames it to Report; the editor's save is told it was renamed
  assert.equal((await save({ name: 'report', code: 'result = 1', folderPath: 'RvQ1' })).json.success, true);
  const h1 = (await load('RvQ1', 'report')).hash;
  assert.equal((await save({ name: 'Report', code: 'result = 1', folderPath: 'RvQ1', previousPath: 'RvQ1/report' })).json.success, true);
  r = await save({ name: 'report', code: 'result = 2', folderPath: 'RvQ1', expectedHash: h1 });
  assert.equal(r.status, 409, r.text);
  assert.match(r.json.error, /renamed to 'RvQ1\/Report'/);
  assert.doesNotMatch(r.json.error, /already exists/);
  assert.deepEqual(ls('RvQ1'), ['Report.meta.json', 'Report.py']);
  assert.match(env.readFile(`${SCRIPTS_DIR}/RvQ1/Report.py`), /result = 1/, 'nothing written');
  // N22: someone changes only the description; a stale save is refused and their description stays
  assert.equal((await save({ name: 'd', code: 'result = 1', description: 'orig', folderPath: 'RvQ2' })).json.success, true);
  const h2 = (await load('RvQ2', 'd')).hash;
  assert.equal((await save({ name: 'd', code: 'result = 1', description: 'theirs', folderPath: 'RvQ2', expectedHash: h2 })).json.success, true);
  r = await save({ name: 'd', code: 'result = 1', description: 'orig', folderPath: 'RvQ2', expectedHash: h2 });
  assert.equal(r.status, 409, r.text); assert.match(r.json.error, /changed by someone else/);
  assert.match(env.readFile(`${SCRIPTS_DIR}/RvQ2/d.meta.json`), /"description": "theirs"/);
  // N23: "*" (the pages' Overwrite) replaces a script that is there, and refuses one deleted meanwhile
  r = await save({ name: 'd', code: 'result = "forced"', description: 'mine', folderPath: 'RvQ2', expectedHash: '*' });
  assert.equal(r.json.success, true, r.text);
  assert.match(env.readFile(`${SCRIPTS_DIR}/RvQ2/d.py`), /forced/);
  await call('POST', '/scripts/delete/d?folder=RvQ2', {});
  r = await save({ name: 'd', code: 'result = "back"', folderPath: 'RvQ2', expectedHash: '*' });
  assert.equal(r.status, 409, r.text); assert.match(r.json.error, /no longer there/);
  assert.equal(env.readFile(`${SCRIPTS_DIR}/RvQ2/d.py`), null, 'a deleted script does not come back');
  env.exec(`rm -rf ${SCRIPTS_DIR}/RvQ1 ${SCRIPTS_DIR}/RvQ2`);
});

// N18: CaseFold is a case-insensitive file system (ciopfs, mounted by the rig), as on Windows or macOS. A case-only folder
// rename must change the folder's own name there too, not just say it did.
const CASEFOLD = process.env.PY3_CASEFOLD === '1';
test('scripts: a case-only folder rename on a case-insensitive file system renames the folder', { skip: CASEFOLD ? false : 'needs ciopfs and FUSE on the host running the rig (PY3_CASEFOLD unset)' }, async () => {
  const SCRIPTS_DIR = '/usr/local/bin/ignition/data/python3-integration/scripts';
  const save = (b) => call('POST', '/scripts/save', { description: '', ...b });
  const ls = (rel) => env.exec(`ls -A ${SCRIPTS_DIR}/${rel}`).out.split('\n').filter(Boolean).sort();
  // the mount really is case-insensitive: a file written as Probe is read back as probe
  env.exec(`echo 1 > ${SCRIPTS_DIR}/CaseFold/Probe.txt`);
  assert.equal(env.readFile(`${SCRIPTS_DIR}/CaseFold/probe.txt`), '1\n', 'CaseFold is not case-insensitive');
  env.exec(`rm -f ${SCRIPTS_DIR}/CaseFold/Probe.txt`);
  assert.equal((await save({ name: 'one', code: 'result = 1', folderPath: 'CaseFold/Alpha' })).json.success, true);
  assert.equal((await save({ name: 'two', code: 'result = 2', folderPath: 'CaseFold/Alpha' })).json.success, true);
  for (const n of ['one', 'two']) {
    const r = await save({ name: n, code: `result = ${n === 'one' ? 1 : 2}`, folderPath: 'CaseFold/alpha', previousPath: `CaseFold/Alpha/${n}` });
    assert.equal(r.json.success, true, r.text);
  }
  assert.deepEqual(ls('CaseFold'), ['alpha'], 'the folder carries its new case on disk');
  assert.deepEqual(ls('CaseFold/alpha'), ['one.meta.json', 'one.py', 'two.meta.json', 'two.py']);
  const list = (await call('GET', '/scripts/list')).json.scripts.filter((s) => /^CaseFold/i.test(s.folderPath || ''));
  assert.deepEqual([...new Set(list.map((s) => s.folderPath))], ['CaseFold/alpha'], JSON.stringify(list));
  env.exec(`rm -rf ${SCRIPTS_DIR}/CaseFold/alpha`);
});
