// Recaptures the gateway web-page pictures in docs/images from a real gateway running the built module.
//   ./gradlew assemble && node tests/screenshots.js          (same environment variables as tests/run.js)
// It starts a throwaway gateway, saves demo scripts, runs some of them (one deliberately fails, so Diagnostics has an error to show),
// then photographs the IDE, the script library, Diagnostics and the Dashboard at 1366x640 and writes the four PNGs. The Designer pictures
// (docs/images/designer-*.png) need a real Designer and are not made here.
const fs = require('node:fs');
const path = require('node:path');
const { withGateway, tmp } = require('./rig');
const { chromium, login, pageFetch, API, AUTH } = require('./lib/gateway');

const OUT = path.resolve(__dirname, '..', 'docs', 'images');
const SCRIPTS = {
  'Demos/production_stats': 'import random, statistics\nrandom.seed(7)\ndays = [round(1000 + random.gauss(0, 60), 1) for _ in range(30)]\nprint("units per day, first week:", days[:7])\nwindow = 7\nfor i in range(window, len(days) + 1, 7):\n    print("rolling %d-day mean ending day %d: %.1f" % (window, i, statistics.mean(days[i - window:i])))\nresult = {"days": len(days), "mean": round(statistics.mean(days), 1), "stdev": round(statistics.stdev(days), 1), "best_day": max(days)}\n',
  'Demos/hello_pool': 'import os, sys\nresult = {"python": sys.version.split()[0], "pid": os.getpid()}\n',
  'Demos/fizzbuzz': 'result = ["FizzBuzz" if n % 15 == 0 else "Fizz" if n % 3 == 0 else "Buzz" if n % 5 == 0 else n for n in range(1, 21)]\n',
  'Demos/word_count': 'text = args[0] if args else "the quick brown fox jumps over the lazy dog the end"\nfrom collections import Counter\nresult = Counter(text.split()).most_common(3)\n',
  'Demos/json_roundtrip': 'import json\ndata = {"tag": "Line1/Speed", "values": [1.5, 2.5, 3.5]}\nresult = json.loads(json.dumps(data)) == data\n',
  'Reports/daily_summary': 'import statistics\nvalues = args[0] if args else [4, 8, 15, 16, 23, 42]\nresult = {"count": len(values), "median": statistics.median(values)}\n',
  'Reports/weekly_rollup': 'import datetime\nresult = (datetime.date(2026, 12, 23) - datetime.timedelta(days=7)).isoformat()\n',
};

(async () => {
  await withGateway({
    name: 'py3-shots',
    fn: async (g) => {
      const dir = tmp();
      for (const [n, code] of Object.entries(SCRIPTS)) {
        const f = path.join(dir, `${n}.py`);
        fs.mkdirSync(path.dirname(f), { recursive: true });
        fs.writeFileSync(f, code);
        fs.writeFileSync(f.replace(/\.py$/, '.meta.json'), JSON.stringify({ name: path.basename(n), description: n === 'Demos/production_stats' ? 'Rolling mean and spread of 30 days of synthetic production-line output' : 'Demo script', author: 'Demo', version: '1.0' }));
      }
      g.exec(`mkdir -p ${g.HOME}/data/python3-integration`, 'root');
      g.cpTo(`${dir}/.`, `${g.HOME}/data/python3-integration/scripts`);
      g.exec(`chown -R ignition:ignition ${g.HOME}/data/python3-integration`, 'root');

      const browser = await chromium.launch();
      try {
        const { ctx, page } = await login(browser, g.url, g.password);
        await page.setViewportSize({ width: 1366, height: 768 });
        const s = await pageFetch(page, 'POST', AUTH, { client_id: 'screenshots' });
        const h = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
        // wait for the saved scripts to be hot-loaded, then give Diagnostics some real runs, two of which fail
        for (let i = 0; i < 60; i++) { const r = await pageFetch(page, 'GET', API + '/scripts/list', undefined, h); if ((r.json.scripts || []).length >= 7) break; await new Promise((r2) => setTimeout(r2, 1000)); }
        for (let i = 0; i < 14; i++) await pageFetch(page, 'POST', API + '/call-script', { scriptPath: 'Demos/fizzbuzz' }, h);
        for (let i = 0; i < 6; i++) await pageFetch(page, 'POST', API + '/call-script', { scriptPath: 'Reports/daily_summary' }, h);
        for (let i = 0; i < 2; i++) await pageFetch(page, 'POST', API + '/exec', { code: 'raise ValueError("a script that raised")' }, h);

        const app = `${g.url}/app/python3-ide`;
        // Every throwaway gateway shows a trial strip at the bottom. The window is made 640 px taller than that strip, and each
        // picture is the 1366x640 above it: the page as a laptop shows it, with nothing of the page cut off.
        const stripTop = () => page.evaluate(() => {
          const tops = [];
          const b = document.querySelector('#trial-banner');
          if (b && b.getBoundingClientRect().height) tops.push(b.getBoundingClientRect().top);
          for (const el of document.querySelectorAll('div, section, footer, aside')) {
            const t = (el.textContent || '').trim().toLowerCase();
            const r = el.getBoundingClientRect();
            if (t.length > 300 || !/trial mode|trial expired/.test(t) || r.height === 0 || r.height > 160) continue;
            if (r.bottom >= window.innerHeight - 2) tops.push(r.top);
          }
          return tops.length ? Math.min(...tops) : window.innerHeight;
        });
        const shot = async (file) => {
          await page.waitForTimeout(800);
          const top = await stripTop();
          if (Math.round(top) !== 640) throw new Error(`${file}: the page above the trial strip is ${top} px tall, not 640`);
          await page.screenshot({ path: path.join(OUT, file), clip: { x: 0, y: 0, width: 1366, height: 640 } });
          console.log('wrote', file);
        };

        await page.goto(app, { waitUntil: 'load' });
        await page.waitForTimeout(1500);
        await page.setViewportSize({ width: 1366, height: 640 + (768 - (await stripTop())) });
        await page.getByRole('button', { name: 'Dashboard', exact: true }).click({ timeout: 30000 });
        await page.getByText('Health Status').first().waitFor({ timeout: 30000 });
        await shot('gateway-dashboard.png');

        await page.getByRole('button', { name: 'IDE', exact: true }).click();
        await page.getByRole('button', { name: 'Load a saved script', exact: false }).or(page.getByText('Load Script')).first().click();
        await page.getByRole('button', { name: 'production_stats' }).click();
        await page.getByText(/Editing:/).waitFor();
        await page.getByRole('button', { name: 'Run script' }).click();
        await page.locator('.ide-output-area').getByText(/rolling 7-day mean/).first().waitFor({ timeout: 30000 });
        await shot('ide-script-editor.png');

        await page.getByRole('button', { name: 'Scripts', exact: true }).click();
        await page.locator('.script-tree-item', { hasText: 'production_stats' }).first().click();
        await page.locator('.script-detail-name', { hasText: 'production_stats' }).waitFor();
        await shot('script-library.png');

        await page.getByRole('button', { name: 'Diagnostics', exact: true }).click();
        await page.getByRole('log', { name: 'Module log' }).waitFor({ timeout: 30000 });
        await shot('diagnostics-view.png');
        await ctx.close();
      } finally { await browser.close(); }
    },
  });
})().catch((e) => { console.error(e); process.exit(1); });
