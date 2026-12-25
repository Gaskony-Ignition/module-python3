// Each gateway must refuse the other version's file, so nobody runs the wrong one without noticing.
//   node tests/refusal.js                                                             8.3.10 gets the 2027 file
//   IGNITION_IMAGE=inductiveautomation/ignition:2027.2.0-beta4 node tests/refusal.js  2027 gets the 8.3 file
// PY3_MODL names a signed file instead of the unsigned build (it must be the file for the OTHER version).
// Same install as the suite, then it asks the gateway what became of the module and quotes the gateway's own words.
// Exit 0 when the module is not running and the gateway says why; 1 when it runs, or the gateway gives no reason.
const path = require('node:path');
const R = require('./rig');
const { chromium, login } = require('./lib/gateway');

R.withGateway({
  name: 'py3-e2e-refusal',
  wrong: true,
  fn: async (g) => {
    const b = await chromium.launch();
    let row = '(not read)';
    try {
      const { page } = await login(b, g.url, g.password);
      await page.goto(`${g.url}/app/platform/system/modules`, { waitUntil: 'networkidle' });
      await page.locator('#modules-data-grid-global-search').fill('Python 3 Integration', { timeout: 30000 });
      await page.getByText('Python 3 Integration').first().waitFor({ timeout: 30000 }).catch(() => {});
      const text = (await page.locator('body').innerText()).replace(/\s+/g, ' ');
      const i = text.indexOf('Python 3 Integration');
      row = i < 0 ? '(not listed)' : text.slice(i, i + 60);
    } finally { await b.close(); }
    // 404: no module serves the route; any other status (401 unauthenticated included) means the module mounted it
    const route = (await fetch(`${g.url}/data/python3integration/api/v1/version`)).status;
    const logs = g.logs().split('\n').filter((l) => R.REFUSED.test(l)).map((l) => l.trim().slice(0, 400));
    console.log(`installed ${path.basename(g.file)} on ${R.IMAGE}`);
    console.log(`Modules page (/app/platform/system/modules): "${row}"`);
    console.log(`module route /data/python3integration/api/v1/version -> ${route}`);
    console.log('gateway log lines refusing the module:\n' + (logs.length ? logs.slice(-4).map((l) => '  ' + l).join('\n') : '  (none)'));
    const running = route !== 404 || /\bRunning\b|\bACTIVE\b/.test(row);
    const said = logs.length > 0;
    const ok = !running && said;
    console.log(`${ok ? 'PASS' : 'FAIL'}  ${R.IMAGE} ${running ? 'RUNS the wrong file' : 'does not run the wrong file'}; ${said ? 'its log refuses it for its version' : 'its log has no version refusal'}`);
    return ok ? 0 : 1;
  },
}).then((c) => process.exit(c), (e) => { console.error(e); process.exit(1); });
