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
// Release run: PY3_MODL=/abs/path/Python3-x.y.z.modl installs that SIGNED module instead of build/'s unsigned one. The rig
// refuses a file that carries no signature, starts the gateway WITHOUT -Dignition.allowunsignedmodules, and does not drive
// the commissioning page (a signed module has no Trust step). Before the restart that first loads the module it puts the file
// in data/var/ignition/modl/ and adds to data/modules.json an entry keyed by the module id with the SHA-1 of the DER of the
// first certificate in the module's certificates.p7b (and the licence's CRC-32 when module.xml names one). It then waits for
// ContextStatus=RUNNING on /system/gwinfo and for the module's route to answer, and fails if the module is quarantined.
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

// Temporary folders the rig makes, removed when the process ends (review 8, N24). Not with KEEP_GATEWAY or REUSE_GATEWAY: a
// kept gateway still mounts the proxy trust store from one of them.
const made = [];
function mkTmp(prefix) {
  const d = fs.mkdtempSync(path.join(os.tmpdir(), prefix));
  made.push(d);
  return d;
}
process.on('exit', () => {
  if (process.env.KEEP_GATEWAY || process.env.REUSE_GATEWAY) return;
  for (const d of made) fs.rmSync(d, { recursive: true, force: true });
});

function findModl() {
  // an empty PY3_MODL must not fall back to the unsigned build: a release run that silently tests the wrong file is worse than none
  if ('PY3_MODL' in process.env && !process.env.PY3_MODL) throw new Error('PY3_MODL is set but empty');
  if (process.env.PY3_MODL) return path.resolve(process.env.PY3_MODL);
  const dir = path.join(REPO, 'build');
  const found = fs.existsSync(dir) ? fs.readdirSync(dir).filter((f) => /^Python3-.*\.unsigned\.modl$/.test(f)) : [];
  if (found.length !== 1) throw new Error(`expected one Python3-*.unsigned.modl in build/ (run ./gradlew assemble), found ${found.length}`);
  return path.join(dir, found[0]);
}

// ---- release run (PY3_MODL) ----
function modlEntry(modl, name) {
  return sh('unzip', ['-p', modl, name], { encoding: 'buffer', allowFail: true });
}
function isSigned(modl) {
  const names = sh('unzip', ['-Z1', modl]).split('\n');
  return names.includes('certificates.p7b') && names.includes('signatures.properties');
}
// SHA-1 (hex) of the DER of the first certificate in the module's certificates.p7b. The file's real form varies, so four are
// read, in this order: (1) PEM text with CERTIFICATE blocks (what a real signed module ships, whatever the name says);
// (2) PEM PKCS7; (3) DER PKCS7; (4) one bare DER X.509.
function certFingerprint(modl) {
  const r = spawnSync('unzip', ['-p', modl, 'certificates.p7b'], { maxBuffer: 16 * 1024 * 1024 });
  if (r.status !== 0 || !r.stdout.length) throw new Error('certificates.p7b could not be read from the module');
  return fingerprintOf(r.stdout);
}
function fingerprintOf(buf) {
  const BLOCK = /-----BEGIN CERTIFICATE-----[\s\S]*?-----END CERTIFICATE-----/;
  const text = buf.toString('latin1');
  let first = (text.match(BLOCK) || [])[0];
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'py3-p7b-'));
  try {
    return fingerprintIn(dir, buf, text, first);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
}
function fingerprintIn(dir, buf, text, first) {
  const BLOCK = /-----BEGIN CERTIFICATE-----[\s\S]*?-----END CERTIFICATE-----/;
  const file = path.join(dir, 'in');
  fs.writeFileSync(file, buf);
  const openssl = (args) => spawnSync('openssl', args, { encoding: 'utf8' });
  if (!first && text.includes('-----BEGIN PKCS7-----')) first = (openssl(['pkcs7', '-in', file, '-print_certs']).stdout.match(BLOCK) || [])[0];
  if (!first) first = (openssl(['pkcs7', '-inform', 'DER', '-in', file, '-print_certs']).stdout.match(BLOCK) || [])[0];
  if (first) {
    const der = Buffer.from(first.replace(/-----[A-Z ]+-----/g, '').replace(/\s+/g, ''), 'base64');
    return crypto.createHash('sha1').update(der).digest('hex');
  }
  // a bare DER certificate: it must parse as one
  const x = openssl(['x509', '-inform', 'DER', '-in', file, '-noout']);
  if (x.status === 0) return crypto.createHash('sha1').update(buf).digest('hex');
  throw new Error('no certificate could be read from certificates.p7b (tried PEM, PEM PKCS7, DER PKCS7 and DER X.509)');
}
// CRC-32 (a number) of the licence file module.xml names, or undefined when it names none
function licenseHash(modl) {
  const xml = sh('unzip', ['-p', modl, 'module.xml']);
  const m = xml.match(/<license>\s*([^<\s][^<]*?)\s*<\/license>/);
  if (!m) return undefined;
  const r = spawnSync('unzip', ['-p', modl, m[1]], { maxBuffer: 16 * 1024 * 1024 });
  if (r.status !== 0) throw new Error(`module.xml names licence ${m[1]} but it is not in the module`);
  return require('node:zlib').crc32(r.stdout);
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
  if (process.env.PY3_MODL) return;   // a signed module has no Trust step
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
// A case-insensitive, case-preserving folder (ciopfs over FUSE), as a Windows or macOS gateway's disk is, mounted into the
// gateway at scripts/CaseFold. FUSE's name caches are off: a cached name would outlive a rename, which no real disk does. Needs ciopfs and /dev/fuse on this host; returns null (and the test that needs it is skipped,
// and reported as skipped) when they are not there.
function mountCaseFold() {
  if (spawnSync('sh', ['-c', 'command -v ciopfs && test -e /dev/fuse']).status !== 0) return null;
  const dir = mkTmp('py3-cf-');
  const src = path.join(dir, 'src');
  const mnt = path.join(dir, 'mnt');
  fs.mkdirSync(src); fs.mkdirSync(mnt);
  fs.chmodSync(src, 0o777); fs.chmodSync(mnt, 0o777); fs.chmodSync(dir, 0o755);
  if (spawnSync('ciopfs', ['-o', 'allow_other,entry_timeout=0,negative_timeout=0,attr_timeout=0', src, mnt]).status !== 0) { fs.rmSync(dir, { recursive: true, force: true }); return null; }
  return {
    mnt,
    unmount() {
      for (const c of [['fusermount3', '-u'], ['fusermount', '-u'], ['umount']]) {
        if (spawnSync(c[0], [...c.slice(1), mnt]).status === 0) break;
      }
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

async function withGateway({ name = 'py3-e2e', projects = [], jvmArgs = [], noPython = false, caseFold = false, fn }) {
  const port = process.env.GATEWAY_PORT || '8088';
  const url = `http://localhost:${port}`;
  if ('PY3_MODL' in process.env) findModl();   // an empty value is refused here, before any container exists
  if (process.env.PY3_MODL) {
    if (!fs.existsSync(process.env.PY3_MODL)) throw new Error(`PY3_MODL ${process.env.PY3_MODL} does not exist`);
    if (!isSigned(process.env.PY3_MODL)) throw new Error(`PY3_MODL ${process.env.PY3_MODL} is not signed (no certificates.p7b and signatures.properties); a release run needs the signed module`);
  }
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
  const cf = caseFold ? mountCaseFold() : null;
  if (cf) mounts.push('-v', `${cf.mnt}:${HOME}/data/python3-integration/scripts/CaseFold`);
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
    IMAGE, '-n', 'py3', '-m', '2048', '--', ...(process.env.PY3_MODL ? [] : ['-Dignition.allowunsignedmodules=true']), ...pyArgs, ...proxyJvm, ...jvmArgs);
  try {
    await until(url, (s) => s.state === 'RUNNING', 'RUNNING after first start');
    const tmp = mkTmp('py3-e2e-');
    const signed = !!process.env.PY3_MODL;
    const inContainer = signed ? `${HOME}/data/var/ignition/modl/${path.basename(findModl())}` : `${HOME}/user-lib/modules/Python3-unsigned.modl`;
    if (signed) docker('exec', '-u', '0', name, 'mkdir', '-p', path.dirname(inContainer));
    docker('cp', findModl(), `${name}:${inContainer}`);
    docker('cp', `${name}:${HOME}/data/modules.json`, path.join(tmp, 'modules.json'));
    const mj = JSON.parse(fs.readFileSync(path.join(tmp, 'modules.json'), 'utf8'));
    mj[MODULE_ID] = { filename: inContainer, onStartup: 'enabled' };
    if (signed) {
      mj[MODULE_ID].certFingerprint = certFingerprint(findModl());
      const lic = licenseHash(findModl());
      if (lic !== undefined) mj[MODULE_ID].licenseAgreementHash = lic;
    }
    fs.writeFileSync(path.join(tmp, 'modules.json'), JSON.stringify(mj, null, 2));
    docker('cp', path.join(tmp, 'modules.json'), `${name}:${HOME}/data/modules.json`);
    for (const p of projects) docker('cp', p, `${name}:${HOME}/data/projects/${path.basename(p)}`);
    docker('exec', '-u', '0', name, 'chown', '-R', 'ignition:ignition', `${HOME}/user-lib/modules`, `${HOME}/data/modules.json`, `${HOME}/data/projects`, `${HOME}/data/var/ignition`);
    // docker made the CaseFold mount's parents as root; the module writes there as ignition
    if (cf) docker('exec', '-u', '0', name, 'chown', 'ignition:ignition', `${HOME}/data/python3-integration`, `${HOME}/data/python3-integration/scripts`, `${HOME}/data/python3-integration/scripts/CaseFold`);
    docker('restart', name);
    if (!signed) {
      await until(url, (s) => s.details === 'COMMISSIONING', 'commissioning screen for the unsigned module');
      await commission(url);
    }
    await until(url, (s) => s.state === 'RUNNING' && !s.details, 'RUNNING with the module');
    if (signed) {
      const gw = await (await fetch(`${url}/system/gwinfo`)).text();
      if (!/ContextStatus=RUNNING/.test(gw)) throw new Error(`/system/gwinfo does not say ContextStatus=RUNNING: ${gw}`);
    }
    // the module's route answers once its hook has started
    let module_up = false;
    for (let i = 0; i < 60; i++) {
      const r = await fetch(`${url}/data/python3integration/api/v1/version`).catch(() => null);
      if (r && r.status !== 404) { module_up = true; break; }
      await new Promise((r2) => setTimeout(r2, 2000));
    }
    // a signed (release) run must never go on without the module: it would be quarantined or refused
    if (signed && !module_up) throw new Error(`the module's route never answered: it is quarantined or was refused. Gateway log:\n${sh('docker', ['logs', '--tail', '80', name], { allowFail: true })}`);
    return await fn({ ...makeCtx(url, password, name), caseFold: !!cf });
  } finally {
    if (!process.env.KEEP_GATEWAY) {
      sh('docker', ['rm', '-f', name], { allowFail: true });
      if (cf) cf.unmount();
    }
  }
}

// A Java trust store holding the proxy's CA bundle (the JVM must trust what the proxy re-signs with).
function makeTrustStore(pemFile) {
  const dir = mkTmp('py3-ca-');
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

const tmp = () => mkTmp('py3-fx-');
module.exports = { fingerprintOf, makeTrustStore, withGateway, tmp, REPO, until, status, HOME, MODULE_ID };
