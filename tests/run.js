// One command runs everything against a throwaway gateway in Docker:
//     cd tests && npm ci && npx playwright install chromium && cd .. && ./gradlew assemble && node tests/run.js
// Optional: TEST_PATTERN=<name regex> runs only matching tests; TEST_FILE=<suite file name> one file.
const { spawnSync } = require('node:child_process');
const notRun = [];
// Runs node's test runner, shows its output, and records every test it skipped: a skipped test did not
// run, and must never read as a pass.
function runTests(args, env) {
  // the reporter is pinned: skips are read from TAP, and Node's default reporter differs between versions and terminals
  const r = spawnSync(process.execPath, ['--test-reporter=tap', ...args], { encoding: 'utf8', maxBuffer: 1 << 28, stdio: ['ignore', 'pipe', 'inherit'], env });
  process.stdout.write(r.stdout);
  for (const m of r.stdout.matchAll(/^ok \d+ - (.*?) # SKIP (.*)$/gm)) notRun.push(`${m[1]} (${m[2]})`);
  return r;
}
const fs = require('node:fs');
const path = require('node:path');
const { withGateway, tmp } = require('./rig');
const fixture = require('./fixtures/project');
const { chromium, login, pageFetch, API } = require('./lib/gateway');

// GET /status as the gateway's admin once the module has left 'starting' (up to 5 minutes: a first start may download Python).
async function pythonState(url, password) {
  const browser = await chromium.launch();
  try {
    const { page } = await login(browser, url, password);
    for (let i = 0; i < 300; i++) {
      const r = await pageFetch(page, 'GET', API + '/status', undefined, {});
      if (r.json && r.json.state && r.json.state !== 'starting') return r.json;
      await new Promise((res) => setTimeout(res, 1000));
    }
    return { state: 'starting', reason: 'still starting after 5 minutes' };
  } finally { await browser.close(); }
}

(async () => {
  const projects = [fixture.build(tmp())];
  let failed = false;
  await withGateway({
    projects,
    caseFold: true,   // scripts/CaseFold on a case-insensitive file system, when this host has ciopfs
    // Gateways whose identity provider does not call its roles Administrator/Designer name their own.
    jvmArgs: ['-Dignition.python3.roles.author=Py3Author', '-Dignition.python3.max.cpu.seconds=3', '-Dignition.python3.exec.timeout.seconds=8'],
    fn: async (g) => {
      // Saved Python 3 scripts the fixture project calls; the module hot-loads dropped .py files.
      const scripts = tmp();
      for (const [name, code] of Object.entries(fixture.scripts)) {
        const f = path.join(scripts, `${name}.py`);
        fs.mkdirSync(path.dirname(f), { recursive: true });
        fs.writeFileSync(f, code);
      }
      g.exec(`mkdir -p ${g.HOME}/data/python3-integration`, 'root');
      g.cpTo(`${scripts}/.`, `${g.HOME}/data/python3-integration/scripts`);
      g.exec(`chown -R ignition:ignition ${g.HOME}/data/python3-integration`, 'root');
      const dir = path.join(__dirname, 'suites');
      const files = fs.readdirSync(dir).filter((f) => f.endsWith('.test.js') && (!process.env.TEST_FILE || process.env.TEST_FILE.split(',').includes(f))).sort();
      if (process.env.TEST_FILE && process.env.TEST_FILE.startsWith('offline-')) return;
      const args = ['--test', '--test-concurrency=1', '--test-timeout=600000'];
      if (process.env.TEST_PATTERN) args.push('--test-name-pattern', process.env.TEST_PATTERN);
      // The module's route answers as soon as its hook starts, but the module finds (or downloads) its Python and starts the
      // pool after that. The suites test a running Python, so they start when GET /status leaves 'starting'; a gateway whose
      // Python failed stops the run here with the module's own reason.
      const st = await pythonState(g.url, g.password);
      if (st.state !== 'ready') throw new Error(`the main gateway has no Python: GET /status says ${JSON.stringify(st)}`);
      const r = runTests([...args, ...files.map((f) => path.join(dir, f))], { ...process.env, GATEWAY_URL: g.url, GATEWAY_PASSWORD: g.password, GATEWAY_CONTAINER: g.name, PY3_CASEFOLD: g.caseFold ? '1' : '' });
      if (r.status !== 0) failed = true;
    },
  });
  // Second gateway: no Python and no network, the first hour of a locked-down plant server.
  if (!process.env.TEST_FILE || process.env.TEST_FILE.startsWith('offline-')) {
    await withGateway({
      name: 'py3-e2e-offline',
      noPython: 'offline',
      jvmArgs: ['-Dignition.python3.roles.author=Nobody', '-Dignition.python3.roles.admin=Nobody'],
      fn: async (g) => {
        const dir = path.join(__dirname, 'suites-offline');
        const files = fs.readdirSync(dir).filter((f) => f.endsWith('.test.js')).sort();
        const r = runTests(['--test', '--test-concurrency=1', '--test-timeout=600000', ...files.map((f) => path.join(dir, f))], { ...process.env, GATEWAY_URL: g.url, GATEWAY_PASSWORD: g.password, GATEWAY_CONTAINER: g.name });
        if (r.status !== 0) failed = true;
      },
    });
  }
  if (notRun.length) {
    console.log(`\nNOT A RELEASE RUN: ${notRun.length} test(s) were skipped (each line says what it needs), so what they check is UNVERIFIED by this run:`);
    for (const n of notRun) console.log(`  - ${n}`);
  }
  // Third gateway: no Python configured, so the module downloads its own at first start (needs the network; fails without it).
  if (!process.env.TEST_FILE || process.env.TEST_FILE.startsWith('download-') || process.env.TEST_FILE.includes('restart') || process.env.TEST_FILE.includes('csrf')) {
    await withGateway({
      name: 'py3-e2e-download',
      noPython: true,
      jvmArgs: ['-Dignition.python3.csrf.expiry.seconds=8'],   // short, so the CSRF expiry test does not wait 8 hours
      fn: async (g) => {
        const dir = path.join(__dirname, 'suites-download');
        const files = fs.readdirSync(dir).filter((f) => f.endsWith('.test.js')).sort();
        const r = runTests(['--test', '--test-concurrency=1', '--test-timeout=900000', ...files.map((f) => path.join(dir, f))], { ...process.env, GATEWAY_URL: g.url, GATEWAY_PASSWORD: g.password, GATEWAY_CONTAINER: g.name });
        if (r.status !== 0) failed = true;
      },
    });
  }
  process.exit(failed ? 1 : (notRun.length ? 3 : 0));
})().catch((e) => { console.error(e); process.exit(1); });
