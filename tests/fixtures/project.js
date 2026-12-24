// Builds the Py3Fixture Ignition project: one Perspective page with a button whose event script
// calls system.python3.*, a gateway timer script, a tag-change script on [System]Gateway/CurrentDateTime, and a Vision
// client startup script. Each script writes what it got back to a file under /tmp/py3-proof (on the machine the script
// runs on: the gateway, or the Vision client's) so the suite can read the real result from disk.
const fs = require('node:fs');
const path = require('node:path');

const PERSP = 'com.inductiveautomation.perspective';
const OUT = '/tmp/py3-proof';
const ts = '2026-12-23T00:00:00Z';

function write(file, data) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, typeof data === 'string' ? data : JSON.stringify(data, null, 2) + '\n');
}
const resource = (files, attributes = {}) => ({
  scope: 'G', version: 1, restricted: false, overridable: true, files,
  attributes: { lastModification: { actor: 'test', timestamp: ts }, ...attributes },
});

// Jython 2.7 body, written to a file in OUT. Tabs, as the Designer writes them.
const proof = (name, expr) => [
  `\timport os, json`,
  `\tif not os.path.isdir('${OUT}'): os.makedirs('${OUT}')`,
  `\ttry:`,
  `\t\tvalue = ${expr}`,
  // A bare except: Jython 2.7 does not catch a Java exception with `except Exception`.
  `\texcept:`,
  `\t\timport sys`,
  `\t\tvalue = 'ERROR: ' + str(sys.exc_info()[1])`,
  `\ttry:`,
  `\t\ttext = value if isinstance(value, basestring) else json.dumps(value)`,
  `\texcept Exception:`,
  `\t\ttext = str(value)`,
  `\tf = open('${OUT}/${name}.txt', 'w')`,
  `\tf.write(text)`,
  `\tf.close()`,
].join('\n') + '\n';

// Every system.python3 function a project script can call, one Perspective button each. A button's
// event script writes what the call returned (or "ERROR: ..." when it raised) to perspective-<name>.txt.
const BUTTONS = [
  ['CallScript', 'system.python3.callScript("Fixture/add", [20, 22])'],
  ['CallScriptKw', 'system.python3.callScript("Fixture/kw", [], {"x": 5})'],
  ['CallScriptVersion', 'system.python3.callScript("Fixture/add", [1, 1], {}, "3.11")'],
  ['CallScriptBadVersion', 'system.python3.callScript("Fixture/add", [1, 1], {}, "2.7")'],
  ['CallScriptMissing', 'system.python3.callScript("Fixture/nope")'],
  ['Exec', 'system.python3.exec("result = 6 * 7")'],
  ['ExecVars', 'system.python3.exec("result = a * b", {"a": 6, "b": 7})'],
  ['ExecError', 'system.python3.exec("raise ValueError(\'boom\')")'],
  ['Eval', 'system.python3.eval("6 * 7")'],
  ['EvalVars', 'system.python3.eval("a + b", {"a": 40, "b": 2})'],
  ['CallModule', 'system.python3.callModule("math", "sqrt", [1764])'],
  ['IsAvailable', 'system.python3.isAvailable()'],
  ['GetVersion', 'system.python3.getVersion()'],
  ['GetPoolStats', 'system.python3.getPoolStats()'],
  ['GetAvailableScripts', 'system.python3.getAvailableScripts()'],
  ['GetDistributionInfo', 'system.python3.getDistributionInfo()'],
  ['GetExecutionStats', 'system.python3.getExecutionStats()'],
  ['Example', 'system.python3.example()'],
  ['ResizePool', 'system.python3.resizePool(3)'],
  ['CheckSyntax', 'system.python3.checkSyntax("x = (")'],
  ['GetCompletions', 'system.python3.getCompletions("import os\\nos.pa", 2, 5)'],
  ['GetAvailableVersions', 'system.python3.getAvailableVersions()'],
  ['GetDefaultVersion', 'system.python3.getDefaultVersion()'],
];

// The system.python3 functions a Vision client has (Python3ClientFunctions: they go to the gateway over module RPC).
// The client startup script calls each and writes what it got back to vision-<name>.txt on the client.
const VISION = BUTTONS.filter(([n]) => /^(CallScript|Exec|Eval|CallModule)/.test(n));

function build(outDir) {
  const root = path.join(outDir, 'Py3Fixture');
  write(path.join(root, 'project.json'), { title: 'Py3 Fixture', description: 'Python 3 module test fixture', enabled: true, inheritable: false });

  // Perspective: /p/call with a button that runs callScript from a Perspective event script.
  const btn = (name, body) => ({
    events: { component: { onActionPerformed: { config: { script: body }, scope: 'G', type: 'script' } } },
    meta: { name }, position: { basis: '30px', grow: 0, shrink: 0 }, props: { text: name }, type: 'ia.input.button',
  });
  const view = {
    custom: {}, params: {}, props: { defaultSize: { height: 640, width: 1366 } },
    root: {
      children: BUTTONS.map(([name, expr]) => btn(name, proof(`perspective-${name}`, expr))),
      meta: { name: 'root' },
      props: { direction: 'column', style: { height: '100%', width: '100%' } },
      type: 'ia.container.flex',
    },
  };
  const vdir = path.join(root, PERSP, 'views', 'Call');
  write(path.join(vdir, 'view.json'), view);
  write(path.join(vdir, 'resource.json'), resource(['view.json']));
  const pc = path.join(root, PERSP, 'page-config');
  write(path.join(pc, 'config.json'), { pages: { '/call': { title: 'call', viewPath: 'Call' } } });
  write(path.join(pc, 'resource.json'), resource(['config.json']));

  // Gateway events. The tag-change script watches a system tag that moves every second, so no tag has to be created.
  const ev = path.join(root, 'ignition');

  const timerBody = proof('timer-callScript', 'system.python3.callScript("Fixture/add", [1, 2])');
  write(path.join(ev, 'timer', 'py3timer', 'handleTimerEvent.py'), 'def handleTimerEvent():\n' + timerBody);
  write(path.join(ev, 'timer', 'py3timer', 'resource.json'),
    resource(['handleTimerEvent.py'], { delay: 3000, fixedDelay: true, sharedThread: true, enabled: true }));

  const tagBody = proof('tag-change-callScript', 'system.python3.callScript("Fixture/add", [10, 5])');
  write(path.join(ev, 'tag-change', 'py3tag', 'onTagChange.py'),
    'def onTagChange(initialChange, newValue, previousValue, event, executionCount):\n' + tagBody);
  write(path.join(ev, 'tag-change', 'py3tag', 'resource.json'),
    resource(['onTagChange.py'], { paths: ['[System]Gateway/CurrentDateTime'], changeTypes: ['ValueChange'], enabled: true }));

  // Vision client startup script (8.3: com.inductiveautomation.vision/startup/onStartup.py, as ScriptConfig.StartupScript
  // reads it). It runs in the client when a user signs in; vision-done.txt is written last, so the suite knows all ran.
  const vs = path.join(root, 'com.inductiveautomation.vision', 'startup');
  const startup = VISION.map(([name, expr]) => proof(`vision-${name}`, expr)).join('') + proof('vision-done', "'done'");
  write(path.join(vs, 'onStartup.py'), 'def onStartup():\n' + startup);
  write(path.join(vs, 'resource.json'), resource(['onStartup.py'], { enabled: true }));
  // A Vision client signs in against the project's user source ("No authentication profile found for project" without
  // one): global-props naming the gateway's internal source "default" (made by tests/fixtures/tools/GlobalPropsGen.java).
  const gp = path.join(root, 'ignition', 'global-props');
  fs.mkdirSync(gp, { recursive: true });
  fs.copyFileSync(path.join(__dirname, 'vision-global-props.data.bin'), path.join(gp, 'data.bin'));
  write(path.join(gp, 'resource.json'), resource(['data.bin']));
  return root;
}

// The saved Python 3 scripts the fixture calls (dropped into the module's script folder).
const scripts = {
  'Fixture/add': 'result = args[0] + args[1]\n',
  'Fixture/kw': 'result = kwargs["x"] * 2\n',
};

module.exports = { build, scripts, OUT, BUTTONS, VISION };
