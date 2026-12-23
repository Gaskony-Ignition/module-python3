// What run.js tells every suite about the gateway it started.
const { spawnSync } = require('node:child_process');

const URL_ = process.env.GATEWAY_URL;
const PASSWORD = process.env.GATEWAY_PASSWORD;
const CONTAINER = process.env.GATEWAY_CONTAINER;
if (!URL_ || !PASSWORD || !CONTAINER) {
  throw new Error('GATEWAY_URL, GATEWAY_PASSWORD and GATEWAY_CONTAINER are set by tests/run.js; run the suites with `node tests/run.js`.');
}

function exec(cmd, user = 'ignition') {
  const r = spawnSync('docker', ['exec', '-u', user, CONTAINER, 'sh', '-c', cmd], { encoding: 'utf8' });
  return { status: r.status, out: (r.stdout || '') + (r.stderr || '') };
}
// Contents of a file inside the gateway container, or null when it is not there.
function readFile(file) {
  const r = exec(`cat ${file}`);
  return r.status === 0 ? r.out : null;
}
async function waitFor(fn, what, seconds = 60) {
  for (let i = 0; i < seconds * 2; i++) {
    const v = await fn();
    if (v) return v;
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error(`timed out waiting for ${what}`);
}

// Restart the gateway container and wait until it is running again.
async function restart() {
  spawnSync('docker', ['restart', CONTAINER], { encoding: 'utf8' });
  await waitFor(async () => {
    try { const j = await (await fetch(`${URL_}/StatusPing`)).json(); return j.state === 'RUNNING' && !j.details; } catch (e) { return false; }
  }, 'gateway running again', 240);
}

module.exports = { restart, url: URL_, password: PASSWORD, container: CONTAINER, exec, readFile, waitFor };
