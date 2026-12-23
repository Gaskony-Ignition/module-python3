// A throwaway Ignition 8.3 gateway in Docker with the unsigned Python 3 module installed.
// The container is always removed, including when the run fails. Needs only Docker and Node.
//
// How 8.3 takes a third-party module (verified against inductiveautomation/ignition:8.3.10):
//   1. the .modl sits in user-lib/modules, owned by the ignition user;
//   2. data/modules.json has an entry { filename, onStartup: "enabled" };
//   3. an unsigned module needs -Dignition.allowunsignedmodules=true (after `--` in the container
//      arguments); on the next start the commissioning page asks to trust the unsigned certificate
//      and accept the licence, which commission() clicks through with Playwright.
//
// Network: containers normally reach GitHub and PyPI directly. On a machine that only has an HTTP
// proxy, set PY3_RIG_PROXY=http://host:port and PY3_RIG_CA=<pem bundle the proxy re-signs with>;
// the rig then runs the container on the host network and gives the JVM and pip the proxy.
//
// Python for the module: by default the module provisions its own (downloads from GitHub).
// PY3_RIG_HOST_PYTHON=/usr/local makes the rig bind-mount that prefix and point the module at
// <prefix>/bin/python3 instead; that is for machines whose containers cannot reach GitHub.
const { spawnSync } = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const REPO = path.resolve(__dirname, '..');
const IMAGE = process.env.IGNITION_IMAGE || 'inductiveautomation/ignition:8.3.10';
const HOME = '/usr/local/bin/ignition';
const MODULE_ID = 'com.gaskony.python3';

function sh(cmd, args, opts = {}) {
  const r = spawnSync(cmd, args, { encoding: 'utf8', timeout: 10 * 60 * 1000, ...opts });
  if (r.status !== 0 && !opts.allowFail) throw new Error(`${cmd} ${args.join(' ')} failed (${r.status}):\n${r.stdout}${r.stderr}`);
  return (r.stdout || '') + (r.stderr || '');
}
const docker = (...a) => sh('docker', a);

function findModl() {
  const dir = path.join(REPO, 'build');
  // The 8.3 file is Python3-X.unsigned.modl; the 2027 file (./gradlew assemble -Ptarget2027) is Python3-X-ignition2027.unsigned.modl.
  // The IGNITION_IMAGE under test picks which one is installed.
  const want2027 = /(^|:)2027/.test(IMAGE.split('/').pop());
  const found = fs.existsSync(dir) ? fs.readdirSync(dir).filter((f) => /^Python3-.*\.unsigned\.modl$/.test(f) && f.includes('-ignition2027') === want2027) : [];
  if (found.length !== 1) throw new Error(`expected one Python3-*.unsigned.modl in build/ (run ./gradlew assemble), found ${found.length}`);
  return path.join(dir, found[0]);
}

async function status(url) {
  try { return await (await fetch(`${url}/StatusPing`)).json(); } catch (_) { return {}; }
}
async function until(url, pred, what, seconds = 240) {
  for (let i = 0; i < seconds / 2; i++) {
    const s = await status(url);
    if (pred(s)) return s;
    await new Promise((r) => setTimeout(r, 2000));
  }
  throw new Error(`gateway never reached: ${what}`);
}

async function commission(url) {
  const { chromium } = require('playwright');
  const b = await chromium.launch();
  try {
    const p = await b.newPage();
    await p.goto(`${url}/welcome`, { waitUntil: 'networkidle' });
    await p.getByText('Trust', { exact: true }).click();
    await p.getByRole('button', { name: 'Trust Unsigned Module' }).click();
    // This module ships no licence agreement, so there is no Review step to accept.
    await p.getByRole('button', { name: 'Finish Setup' }).click();
    await p.getByRole('button', { name: 'Start Gateway' }).click();
    await p.waitForTimeout(1500);
  } finally { await b.close(); }
}

// Brings a gateway up with the module (and optional project folders), runs fn(ctx), removes the gateway.
// ctx = { url, password, name, restart(jvmArgs), exec(cmd) , cpFrom, cpTo }
async function withGateway({ name = 'py3-e2e', projects = [], jvmArgs = [], noPython = false, fn }) {
  const port = process.env.GATEWAY_PORT || '8088';
  const url = `http://localhost:${port}`;
  let password = crypto.randomBytes(15).toString('base64url');
  const hostPy = noPython ? '' : process.env.PY3_RIG_HOST_PYTHON;
  const pyArgs = hostPy ? [`-Dignition.python3.path=/opt/hostpy/bin/python3`] : [];
  // Development only: REUSE_GATEWAY=1 keeps one gateway between runs (the new .modl and the
  // projects are re-copied and the gateway restarted). KEEP_GATEWAY=1 leaves it running.
  // A CI run, or a new maintainer's run, uses neither.
  const reuse = process.env.REUSE_GATEWAY && sh('docker', ['ps', '-q', '-f', `name=^${name}$`], { allowFail: true }).trim();
  if (reuse) {
    // the gateway keeps the password it was created with; it is stored on the container (a throwaway one)
    password = sh('docker', ['inspect', '-f', '{{index .Config.Labels "py3rig.password"}}', name]).trim();
    docker('cp', findModl(), `${name}:${HOME}/user-lib/modules/Python3-unsigned.modl`);
    for (const p of projects) {
      sh('docker', ['exec', '-u', '0', name, 'rm', '-rf', `${HOME}/data/projects/${path.basename(p)}`]);
      docker('cp', p, `${name}:${HOME}/data/projects/${path.basename(p)}`);
    }
    docker('exec', '-u', '0', name, 'chown', '-R', 'ignition:ignition', `${HOME}/user-lib/modules`, `${HOME}/data/projects`);
    docker('restart', name);
    await until(url, (s) => s.state === 'RUNNING' && !s.details, 'RUNNING after restart');
    return await fn(makeCtx(url, password, name));
  }
  sh('docker', ['rm', '-f', name], { allowFail: true });
  const mounts = hostPy ? ['-v', `${hostPy}:/opt/hostpy:ro`] : [];
  const proxy = noPython === 'offline' ? '' : process.env.PY3_RIG_PROXY;
  const netArgs = [];
  const proxyJvm = [];
  if (proxy) {
    const u = new URL(proxy);
    const jks = makeTrustStore(process.env.PY3_RIG_CA);
    netArgs.push('--network', 'host', '-v', `${jks}:/opt/proxy-ca.jks:ro`, '-v', `${process.env.PY3_RIG_CA}:/opt/proxy-ca.pem:ro`,
      '-e', `HTTPS_PROXY=${proxy}`, '-e', `HTTP_PROXY=${proxy}`, '-e', 'NO_PROXY=localhost,127.0.0.1',
      '-e', 'PIP_CERT=/opt/proxy-ca.pem', '-e', 'SSL_CERT_FILE=/opt/proxy-ca.pem');
    proxyJvm.push(`-Dhttps.proxyHost=${u.hostname}`, `-Dhttps.proxyPort=${u.port}`, '-Dhttp.nonProxyHosts=localhost|127.0.0.1',
      '-Djavax.net.ssl.trustStore=/opt/proxy-ca.jks', '-Djavax.net.ssl.trustStorePassword=changeit', '-Djdk.http.auth.tunneling.disabledSchemes=');
  } else {
    netArgs.push('-p', `${port}:8088`);
  }
  if (noPython === 'offline') {
    // A locked-down plant server: the names the module downloads from do not answer.
    for (const h of ['github.com', 'objects.githubusercontent.com', 'release-assets.githubusercontent.com', 'pypi.org', 'files.pythonhosted.org']) {
      netArgs.push('--add-host', `${h}:127.0.0.1`);
    }
  }
  docker('run', '-d', '--name', name, '--label', `py3rig.password=${password}`, ...netArgs, '-m', '3g', ...mounts,
    '-e', 'ACCEPT_IGNITION_EULA=Y', '-e', 'GATEWAY_ADMIN_USERNAME=admin', '-e', `GATEWAY_ADMIN_PASSWORD=${password}`,
    '-e', 'IGNITION_EDITION=standard', '-e', 'TZ=UTC',
    IMAGE, '-n', 'py3', '-m', '2048', '--', '-Dignition.allowunsignedmodules=true', ...pyArgs, ...proxyJvm, ...jvmArgs);
  try {
    await until(url, (s) => s.state === 'RUNNING', 'RUNNING after first start');
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'py3-e2e-'));
    docker('cp', findModl(), `${name}:${HOME}/user-lib/modules/Python3-unsigned.modl`);
    docker('cp', `${name}:${HOME}/data/modules.json`, path.join(tmp, 'modules.json'));
    const mj = JSON.parse(fs.readFileSync(path.join(tmp, 'modules.json'), 'utf8'));
    mj[MODULE_ID] = { filename: `${HOME}/user-lib/modules/Python3-unsigned.modl`, onStartup: 'enabled' };
    fs.writeFileSync(path.join(tmp, 'modules.json'), JSON.stringify(mj, null, 2));
    docker('cp', path.join(tmp, 'modules.json'), `${name}:${HOME}/data/modules.json`);
    for (const p of projects) docker('cp', p, `${name}:${HOME}/data/projects/${path.basename(p)}`);
    docker('exec', '-u', '0', name, 'chown', '-R', 'ignition:ignition', `${HOME}/user-lib/modules`, `${HOME}/data/modules.json`, `${HOME}/data/projects`);
    docker('restart', name);
    await until(url, (s) => s.details === 'COMMISSIONING', 'commissioning screen for the unsigned module');
    await commission(url);
    await until(url, (s) => s.state === 'RUNNING' && !s.details, 'RUNNING with the module');
    // the module's route answers once its hook has started
    for (let i = 0; i < 60; i++) {
      const r = await fetch(`${url}/data/python3integration/api/v1/version`).catch(() => null);
      if (r && r.status !== 404) break;
      await new Promise((r2) => setTimeout(r2, 2000));
    }
    return await fn(makeCtx(url, password, name));
  } finally {
    if (!process.env.KEEP_GATEWAY) sh('docker', ['rm', '-f', name], { allowFail: true });
  }
}

// A Java trust store holding the proxy's CA bundle (the JVM must trust what the proxy re-signs with).
function makeTrustStore(pemFile) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'py3-ca-'));
  const jks = path.join(dir, 'proxy-ca.jks');
  const certs = fs.readFileSync(pemFile, 'utf8').match(/-----BEGIN CERTIFICATE-----[\s\S]*?-----END CERTIFICATE-----/g) || [];
  certs.forEach((c, i) => {
    const f = path.join(dir, `c${i}.pem`);
    fs.writeFileSync(f, c + '\n');
    sh('keytool', ['-importcert', '-noprompt', '-alias', `ca${i}`, '-file', f, '-keystore', jks, '-storepass', 'changeit'], { allowFail: true });
  });
  return jks;
}

function makeCtx(url, password, name) {
  return {
      url, password, name,
      exec: (cmd, user = 'ignition') => sh('docker', ['exec', '-u', user, name, 'sh', '-c', cmd], { allowFail: true }),
      logs: () => sh('docker', ['logs', name], { allowFail: true }),
      cpTo: (src, dst) => docker('cp', src, `${name}:${dst}`),
      cpFrom: (src, dst) => docker('cp', `${name}:${src}`, dst),
      restart: async () => { docker('restart', name); await until(url, (s) => s.state === 'RUNNING' && !s.details, 'RUNNING after restart'); },
      HOME,
  };
}

const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), 'py3-fx-'));
module.exports = { withGateway, tmp, REPO, until, status, HOME, MODULE_ID };
