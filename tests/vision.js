// The Vision client suite: a real Ignition (8.3.10, or 2027 when IGNITION_IMAGE names it) Vision client of the Py3Fixture project, in the same container as the
// Designer suite (tests/designer-image), signed in to a throwaway gateway with this module installed. The project's Vision
// client startup script calls every system.python3 function a Vision client has; the client writes what each returned
// to /tmp/py3-proof on the client's own disk, and this suite reads those files out of the client container.
//
//   node tests/vision.js                         # the unsigned build in build/ (./gradlew assemble)
//   PY3_MODL=/abs/Python3-x.y.z.modl node tests/vision.js   # the signed release file (see tests/rig.js)
//
// Where it runs: as tests/designer.js (Docker, Xvfb, xdotool, xclip, wmctrl, openbox, a JDK 17+; on 2027 a JDK 25+, to
// build tests/vision-rpc against the gateway's Java 25 jars). The client is started
// by tests/designer-image/launch.sh with SCOPE=C: the gateway image's own launch client downloads the Vision client from
// the gateway, as legacyClient.sh and the native Vision Client Launcher do, and the client runs with the probe agent
// (tests/designer-probe/Probe.java), which only reads. Sign-in is typed with xdotool into the client's login window.
//
// VZ_KEEP=1 leaves the gateway (with KEEP_GATEWAY=1), the client and the display up.
const test = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const { withGateway, tmp, IMAGE, is2027 } = require('./rig');
const { requireJdk } = require('./lib/jdk');
const fixture = require('./fixtures/project');
const dz = require('./designer');

// VisionRpc loads the gateway's own client classes: 2027's are Java 25. Checked here, before a gateway starts.
requireJdk(is2027(IMAGE) ? 25 : 17);

const E = process.env;
const C = 'py3-vision';
const GW = 'py3-vision-gw';
const PROJECT = 'Py3Fixture';
const { waitFor, find, tap, key, type, run, state } = dz;

// a file on the Vision client's disk (the client container), or null
const clientFile = (p) => { const r = spawnSync('docker', ['exec', C, 'cat', p], { encoding: 'utf8' }); return r.status === 0 ? r.stdout : null; };
const proof = (name) => clientFile(`${fixture.OUT}/vision-${name}.txt`);

let release;
const held = new Promise((r) => { release = r; });
let gwRun;
const gwReady = new Promise((resolve, reject) => {
  gwRun = withGateway({ name: GW, projects: [fixture.build(tmp())], fn: async (g) => { resolve(g); await held; } }).catch(reject);
});

async function cleanup() {
  if (state.cleaned) return;
  state.cleaned = true;
  if (state.browser) await state.browser.close().catch(() => {});
  if (E.VZ_KEEP) {
    for (const p of state.procs) p.unref();
    console.log(`# kept ${C} and display ${dz.DISPLAY}`);
  } else {
    run('docker', ['rm', '-f', C], { allowFail: true });
    for (const p of state.procs) p.kill();
    if (state.probeDir) fs.rmSync(state.probeDir, { recursive: true, force: true });
  }
  if (release) release();
  if (gwRun) await gwRun;
}
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => { cleanup().finally(() => process.exit(130)); });

// Starts the Vision client of PROJECT and returns once the probe in it answers.
async function startClient(url) {
  run('docker', ['rm', '-f', C], { allowFail: true });
  run('docker', ['run', '-d', '--name', C, '--network', 'host', '-v', '/tmp/.X11-unix:/tmp/.X11-unix',
    '-v', `${dz.buildProbe()}:/opt/dprobe.jar:ro`, '-v', `${path.join(__dirname, 'designer-image', 'launch.sh')}:/opt/launch.sh:ro`,
    '-e', `DISPLAY=${dz.DISPLAY}`, '-e', 'HOME=/tmp/vzhome', '-e', `PROBE_PORT=${dz.PROBE_PORT}`, '-e', `GATEWAY=${url}`,
    '-e', 'SCOPE=C', '-e', `PROJECT=${PROJECT}`, dz.IMAGE, '/opt/launch.sh']);
}

// The client's login window (the client's main frame, which has no title): its user name and password fields.
async function loginFields() {
  return waitFor(async () => {
    const all = (await find('', 'JTextField')).filter((c) => c.showing && c.w > 0);
    const user = all.find((c) => c.name === 'clientUserNameTestField');
    const pass = all.find((c) => c.name === 'clientPasswordTextField');
    return user && pass && { user, pass };
  }, 300000, 'the Vision client login window', 2000);
}

test.before(async () => {
  const g = await gwReady;
  state.url = g.url;
  state.password = g.password;
  dz.buildImage();
  await dz.startDisplay();
  state.rest = await dz.restSession(g.url, g.password);
  for (const [name, code] of Object.entries(fixture.scripts)) {
    const i = name.lastIndexOf('/');
    const r = await state.rest('POST', '/scripts/save', { description: '', name: name.slice(i + 1), folderPath: i > 0 ? name.slice(0, i) : '', code });
    assert.equal(r.json.success, true, r.text);
  }
  await startClient(g.url);
  const f = await loginFields();
  await tap(f.user); key('ctrl+a'); type('admin');
  await tap(f.pass); type(g.password);
  key('Return');
}, { timeout: 45 * 60 * 1000 });
test.after(cleanup);

// What the Vision client startup script got back from each system.python3.<function>, exactly: a Python int reaches a
// Vision script as an int ('42'), as it does in gateway scope, and a float as a float (math.sqrt: '42.0').
const EXPECT = {
  CallScript: (v) => assert.equal(v, '42'),
  CallScriptKw: (v) => assert.equal(v, '10'),
  CallScriptVersion: (v) => assert.equal(v, '2'),
  CallScriptBadVersion: (v) => assert.match(v, /^ERROR.*2\.7/s),
  CallScriptMissing: (v) => assert.match(v, /^ERROR.*Script not found/s),
  Exec: (v) => assert.equal(v, '42'),
  ExecVars: (v) => assert.equal(v, '42'),
  ExecError: (v) => assert.match(v, /^ERROR.*boom/s),
  Eval: (v) => assert.equal(v, '42'),
  EvalVars: (v) => assert.equal(v, '42'),
  CallModule: (v) => assert.equal(v, '42.0'),
};

test('Vision client startup script: system.python3.exec, eval, callModule and callScript run on the gateway from a real Vision client (ClientHook, scriptingCall)', async () => {
  assert.deepEqual(Object.keys(EXPECT).sort(), fixture.VISION.map((b) => b[0]).sort(), 'EXPECT must cover every Vision call in the fixture');
  const done = await waitFor(() => proof('done'), 180000, 'the client startup script to finish (vision-done.txt)', 1000)
    .catch((e) => { throw new Error(`${e.message}\n# client log:\n${run('docker', ['logs', '--tail', '60', C], { allowFail: true })}`); });
  assert.equal(done, 'done');
  const got = Object.fromEntries(fixture.VISION.map(([n]) => [n, proof(n)]));
  console.log(`# vision results: ${JSON.stringify(got)}`);
  for (const [name] of fixture.VISION) EXPECT[name](got[name]);
});

test('the gateway audit log records the Vision client\'s calls under the signed-in user', async () => {
  // Fixture/kw and Fixture/nope are called only by the client startup script in this suite (the gateway timer and tag
  // scripts call Fixture/add, with no user)
  const r = run('docker', ['exec', GW, 'sh', '-c', 'cat /usr/local/bin/ignition/logs/python3-audit-*.log'], { allowFail: true });
  const lines = r.split('\n').filter((l) => l.startsWith('{')).map((l) => JSON.parse(l));
  const kw = lines.find((e) => e.endpoint === 'SCRIPT:system.python3.callScript Fixture/kw');
  const nope = lines.find((e) => e.endpoint === 'SCRIPT:system.python3.callScript Fixture/nope');
  assert.ok(kw && nope, `no audit line for the client's callScript calls: ${r.slice(-1500)}`);
  assert.equal(kw.user, 'admin'); assert.equal(kw.success, true);
  assert.equal(nope.user, 'admin'); assert.equal(nope.success, false); assert.match(nope.error, /Script not found/);
});

// The client's own RPC call (POST /data/rpc/com.gaskony.python3/python3/scriptingCall, X-Ignition-Session and scope C,
// gzip'd protobuf), sent by tests/vision-rpc/VisionRpc.java built against the gateway's own Ignition jars. sid '' sends no
// session header, as a client that has not signed in has none to send.
let rpcDir;
function visionRpc(sid, fn, args) {
  if (!rpcDir) {
    rpcDir = tmp();
    run('docker', ['cp', `${GW}:/usr/local/bin/ignition/lib/core/common`, path.join(rpcDir, 'lib')]);
    run('javac', ['-encoding', 'UTF-8', '--release', '17', '-d', rpcDir, '-cp', path.join(rpcDir, 'lib', '*'), path.join(__dirname, 'vision-rpc', 'VisionRpc.java')]);
  }
  const r = spawnSync('java', ['-cp', `${path.join(rpcDir, 'lib', '*')}${path.delimiter}${rpcDir}`, 'VisionRpc', state.url, sid, fn, JSON.stringify(args)], { encoding: 'utf8' });
  const line = (r.stdout || '').trim().split('\n').pop();
  assert.equal(r.status, 0, `VisionRpc failed: ${r.stdout}${r.stderr}`);
  return JSON.parse(line);
}
// The running gateway's build number, which a Vision client sends to sign in and an older one is refused:
// the last part of ignition.version in common.jar (8.3.10.2026100610, 2027.2.0.2026121423-beta4).
function gatewayBuild() {
  const jar = path.join(tmp(), 'common.jar');
  run('docker', ['cp', `${GW}:/usr/local/bin/ignition/lib/core/common/common.jar`, jar]);
  const props = run('unzip', ['-p', jar, 'common.properties']);
  const m = /^ignition\.version=\d+\.\d+\.\d+\.(\d+)/m.exec(props);
  assert.ok(m, `no build number in the gateway's common.properties: ${props}`);
  return m[1];
}
// What the Vision client sends to sign in (captured from the real client in this suite): JSON, scope C.
async function visionPost(route, body, sid) {
  const h = { 'X-Ignition-Scope': 'C', 'Content-Type': 'application/json;charset=UTF-8' };
  if (sid) h['X-Ignition-Session'] = sid;
  const r = await fetch(`${state.url}/data/vision/client/${route}`, { method: 'POST', headers: h, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text();
  let json = null;
  try { json = JSON.parse(text); } catch (e) { /* logout answers with no body */ }
  return { status: r.status, text, json };
}

// N32 (review 9): a Vision client that has not signed in, at its login window or after signing out, has no session the
// RPC route accepts, so it cannot call callScript; a signed-in Vision user still can. The gateway refuses a session with no
// signed-in user too (Python3RpcHandler.requireScriptingRole, unit-tested by RpcRoleGateTest), but Ignition 8.3.10 issues
// no such Vision session, so that refusal cannot be reached from here; this test checks the platform's half live.
test('a Vision client that has not signed in cannot call system.python3.callScript; a signed-in Vision user can', async () => {
  const add = ['Fixture/add', [20, 22], null, null];
  // what the client does before it shows its login window: the handshake answers "not authorised" and issues no session
  const hs = await visionPost('handshake/' + PROJECT, { versionHash: 0, locale: 'en-US' });
  assert.equal(hs.status, 200, hs.text);
  assert.equal(hs.json.data.authorized, false, hs.text);
  assert.doesNotMatch(hs.text, /sessionId/i, 'the pre-login handshake must issue no session');
  // at the login window the client has no session id to send
  const pre = visionRpc('', 'callScript', add);
  assert.equal(pre.status, 403, JSON.stringify(pre)); assert.match(pre.error, /Missing session ID/);
  const madeUp = visionRpc('notASession', 'callScript', add);
  assert.equal(madeUp.status, 403, JSON.stringify(madeUp)); assert.match(madeUp.error, /Invalid session/);
  // signed in, as the client signs in: callScript runs
  const q = `build_number=${gatewayBuild()}&timezone_id=Etc%2FUTC&remote_host=127.0.0.1&project_name=${PROJECT}`;
  const li = await visionPost(`login/classic?${q}`, { username: 'admin', password: state.password });
  const sid = li.json && li.json.data && li.json.data.value && li.json.data.value.sessionId;
  assert.ok(sid, `no session from the Vision sign-in: ${li.status}`);
  const ok = visionRpc(sid, 'callScript', add);
  assert.equal(ok.status, 200, JSON.stringify(ok));
  assert.match(ok.result || '', /^\{/, `the signed-in call was refused: ${JSON.stringify(ok)}`);
  assert.deepEqual(JSON.parse(ok.result), { success: true, result: 42 });
  // signed out (the client is back at its login window): the same session id is refused
  const lo = await visionPost('logout', undefined, sid);
  assert.equal(lo.status, 200, lo.text);
  const after = visionRpc(sid, 'callScript', add);
  assert.equal(after.status, 403, JSON.stringify(after)); assert.match(after.error, /Invalid session/);
});
