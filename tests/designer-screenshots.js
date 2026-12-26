// Recaptures the five Designer pictures in docs/images (designer-*.png) from the real Designer, set up as tests/designer.js sets
// it up: a throwaway gateway with the built module, the Designer in its container on an Xvfb display, real X input.
//   ./gradlew assemble && node tests/designer-screenshots.js        (same requirements and environment as tests/designer.js)
// The display runs at 2x (the Designer at -Dsun.java2d.uiScale=2), so the pictures are at 2x device scale. Each picture is the
// root window cropped to the part it shows; no pixel is changed.
process.env.DZ_SCALE = '2';
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const dz = require('./designer');
const { withGateway, tmp } = require('./rig');
const fixture = require('./fixtures/project');

const OUT = path.resolve(__dirname, '..', 'docs', 'images');
const S = 2;
const DEMOS = {
  'Demos/ProductionStats': 'import random, statistics\nrandom.seed(7)\ndays = [round(1000 + random.gauss(0, 60), 1) for _ in range(30)]\nprint("units per day, first week:", days[:7])\nfor i in range(7, len(days) + 1, 7):\n    print("rolling 7-day mean ending day %d: %.1f" % (i, statistics.mean(days[i - 7:i])))\nresult = {"days": len(days), "mean": round(statistics.mean(days), 1), "stdev": round(statistics.stdev(days), 1), "best_day": max(days)}',
  'Demos/hello_pool': 'import os, sys\nresult = {"python": sys.version.split()[0], "pid": os.getpid()}',
  'Demos/fizzbuzz': 'result = ["FizzBuzz" if n % 15 == 0 else "Fizz" if n % 3 == 0 else "Buzz" if n % 5 == 0 else n for n in range(1, 21)]',
  'Demos/word_count': 'from collections import Counter\nresult = Counter("the quick brown fox jumps over the lazy dog the end".split()).most_common(3)',
  'Reports/daily_summary': 'import statistics\nvalues = args[0] if args else [4, 8, 15, 16, 23, 42]\nresult = {"count": len(values), "median": statistics.median(values)}',
  'Reports/weekly_rollup': 'import datetime\nresult = (datetime.date(2026, 12, 23) - datetime.timedelta(days=7)).isoformat()',
};

// The root window, cropped to a box given in the Designer's own (logical) coordinates.
function crop(file, x, y, w, h) {
  const raw = path.join(OUT, `.raw-${file}`);
  spawnSync('import', ['-window', 'root', raw], { env: { ...process.env, DISPLAY: dz.DISPLAY } });
  const r = spawnSync('convert', [raw, '-crop', `${Math.round(w * S)}x${Math.round(h * S)}+${Math.round(x * S)}+${Math.round(y * S)}`, '+repage', path.join(OUT, file)]);
  fs.rmSync(raw, { force: true });
  if (r.status !== 0) throw new Error(`convert: ${r.stderr}`);
  console.log('wrote', file);
}

(async () => {
  await withGateway({
    name: 'py3-designer-gw',
    projects: [fixture.build(tmp())],
    fn: async (g) => {
      try {
        await dz.setUp(g);
        // the fixture project's timer and tag scripts call these: without them the log fills with "not found"
        for (const [p, code] of Object.entries(fixture.scripts)) {
          const i = p.lastIndexOf('/');
          await dz.save({ name: p.slice(i + 1), folderPath: i > 0 ? p.slice(0, i) : '', code });
        }
        for (const [p, code] of Object.entries(DEMOS)) {
          const i = p.lastIndexOf('/');
          await dz.save({ name: p.slice(i + 1), folderPath: p.slice(0, i), code,
            description: p === 'Demos/ProductionStats' ? 'Rolling mean and spread of 30 days of synthetic production-line output' : 'Demo script' });
        }
        // some real runs, two of which fail, for Diagnostics
        for (let i = 0; i < 12; i++) await dz.rest('POST', '/call-script', { scriptPath: 'Demos/fizzbuzz' });
        for (let i = 0; i < 2; i++) await dz.rest('POST', '/exec', { code: 'raise ValueError("a script that raised")' });

        // Tools menu, open
        dz.activate(dz.state.main);
        const tools = (await dz.find(dz.MAIN(), 'JMenu', '^Tools$')).find((m) => m.showing);
        await dz.tap(tools);
        const item = await dz.waitFor(async () => (await dz.find('', 'JMenuItem', '^Python 3 Script Console v')).find((x) => x.showing), 10000, 'the menu item');
        await dz.sleep(800);
        // the whole menu: down to the bottom of its last item and the popup's border, never through a row
        const menuItems = (await dz.find('', 'JMenuItem')).filter((x) => x.showing && x.w > 0 && Math.abs(x.x - item.x) <= 4);
        const menuBottom = Math.max(...menuItems.map((x) => x.y + x.h));
        crop('designer-tools-menu.png', tools.x - 4, 0, 560, menuBottom + 6);
        dz.key('Escape');

        // Project Browser: the Python 3 Scripts node with Demos and Reports open, its own icons, beside the built-in nodes
        await dz.pbMenu('', 'Refresh');
        await dz.expandPb('Demos'); await dz.expandPb('Reports');
        await dz.sleep(800);
        // Whole rows only: the Project Browser panel is shorter than the tree, so scroll it (wheel) until the last row under
        // Python 3 Scripts lies wholly inside the panel, then crop from the top of a whole row two above the root to the bottom
        // of that last row. A row the panel cuts would read as a fault.
        const navTree = async () => {
          const t = (await dz.probe('trees', dz.MAIN())).find((x) => /NavTree/.test(x.renderer));
          const c = (await dz.find(dz.MAIN(), 'JTree')).find((x) => x.showing && x.x === t.x && x.y === t.y);
          const rows = t.rows;
          const ri = rows.findIndex((r) => r.text === 'Python 3 Scripts');
          let li = ri;
          while (li + 1 < rows.length && rows[li + 1].depth > rows[ri].depth) li++;
          return { rows, ri, li, top: c.visY, bottom: c.visY + c.visH, c };
        };
        let nt = await navTree();
        for (let i = 0; i < 20 && nt.rows[nt.li].ry + nt.rows[nt.li].rh > nt.bottom; i++) {
          dz.click(...dz.centre(nt.c), 5);
          await dz.sleep(300);
          nt = await navTree();
        }
        const lastRow = nt.rows[nt.li];
        if (lastRow.ry + lastRow.rh > nt.bottom) throw new Error(`the Project Browser cannot show ${lastRow.text} whole`);
        let fi = Math.max(0, nt.ri - 2);
        while (nt.rows[fi].ry < nt.top) fi++;
        const cropTop = nt.rows[fi].ry - 2;
        crop('designer-project-browser-tree.png', 0, cropTop, 340, lastRow.ry + lastRow.rh + 2 - cropTop);

        // the Console: ProductionStats, side by side, run
        await dz.consoleOpen();
        dz.run('wmctrl', ['-F', '-r', dz.state.consoleTitle, '-e', `0,${100 * S},${60 * S},${1500 * S},${900 * S}`], { env: dz.xenv, allowFail: true });
        await dz.sleep(1500);
        await dz.loadInConsole('Demos/ProductionStats');
        await dz.press(dz.CONSOLE, 'Split');
        await dz.runCode();
        await dz.sleep(1000);
        let w = await dz.hasWin(dz.CONSOLE);
        crop('designer-script-editor.png', w.x, w.y, w.w, w.h);

        // autocomplete: members of an imported module, from Jedi on the gateway
        await dz.press(dz.CONSOLE, 'Split');
        await dz.setCode('import statistics\nstatistics.me');
        let items = [];
        for (let i = 0; i < 4 && !items.length; i++) {
          dz.activate(dz.state.consoleTitle); dz.key('ctrl+End', 'ctrl+space');
          items = await dz.waitFor(async () => (await dz.probe('lists', '')).flatMap((l) => l.items), 4000, 'the completion list').catch(() => []);
        }
        dz.key('Down');
        await dz.sleep(2000);
        const ed = (await dz.find(dz.CONSOLE, 'RSyntaxTextArea'))[0];
        crop('designer-autocomplete.png', ed.visX, ed.visY - 4, 940, 300);
        dz.key('Escape');

        // the Diagnostics dialog
        await dz.press(dz.CONSOLE, 'Diagnostics');
        w = await dz.waitWin('^Python 3 Diagnostics$');
        await dz.waitFor(async () => ((await dz.probe('tables', '^Python 3 Diagnostics$'))[0] || { rows: [] }).rows.length > 0, 30000, 'log rows');
        await dz.sleep(1500);
        w = await dz.hasWin('^Python 3 Diagnostics$');
        crop('designer-diagnostics.png', w.x, w.y, w.w, w.h);
      } finally {
        await dz.tearDown();
      }
    },
  });
})().catch((e) => { console.error(e); process.exit(1); });
