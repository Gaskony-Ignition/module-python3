// Builds the Py3Fixture Ignition project: one Perspective page with a button whose event script
// calls system.python3.*, a gateway timer script, and a tag-change script on [System]Gateway/CurrentDateTime. Each script writes
// what it got back to a file under /tmp/py3-proof so the suite can read the real result from disk.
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
  `\texcept Exception, e:`,
  `\t\tvalue = 'ERROR: ' + str(e)`,
  `\tf = open('${OUT}/${name}.txt', 'w')`,
  `\tf.write(json.dumps(value) if not isinstance(value, basestring) else value)`,
  `\tf.close()`,
].join('\n') + '\n';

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
      children: [
        btn('CallScript', proof('perspective-callScript', 'system.python3.callScript("Fixture/add", [20, 22])')),
        btn('Exec', proof('perspective-exec', 'system.python3.exec("result = 6 * 7")')),
        btn('Eval', proof('perspective-eval', 'system.python3.eval("6 * 7")')),
        btn('CallModule', proof('perspective-callModule', 'system.python3.callModule("math", "sqrt", [1764])')),
      ],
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
  return root;
}

// The saved Python 3 scripts the fixture calls (dropped into the module's script folder).
const scripts = {
  'Fixture/add': 'result = args[0] + args[1]\n',
};

module.exports = { build, scripts, OUT };
