// Self-test (no gateway, no Docker): the rig removes the temporary folders it makes when the process ends (review 8, N24: 37
// py3-* folders were left in /tmp after a review's runs). A child process uses each helper that makes one, with its own
// TMPDIR, and that TMPDIR must be empty once it has exited. Run: node --test tests/rig.tmp.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

test('tmp(), fingerprintOf() and the proxy trust store leave nothing in TMPDIR once the process ends', (t) => {
  const box = fs.mkdtempSync(path.join(os.tmpdir(), 'py3-tmptest-'));
  t.after(() => fs.rmSync(box, { recursive: true, force: true }));
  const pem = path.join(box, 'c.pem');
  const k = spawnSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', path.join(box, 'k.pem'), '-out', pem,
    '-subj', '/CN=rig-tmp-selftest', '-days', '1'], { encoding: 'utf8' });
  assert.equal(k.status, 0, k.stderr);
  const work = path.join(box, 'tmp');
  fs.mkdirSync(work);
  const script = `
    const fs = require('node:fs');
    const rig = require(${JSON.stringify(path.join(__dirname, 'rig'))});
    const d = rig.tmp(); fs.writeFileSync(d + '/x', 'x');
    rig.fingerprintOf(fs.readFileSync(${JSON.stringify(pem)}));
    rig.makeTrustStore(${JSON.stringify(pem)});
    console.log(fs.readdirSync(${JSON.stringify(work)}).length);`;
  const r = spawnSync(process.execPath, ['-e', script], { env: { ...process.env, TMPDIR: work, KEEP_GATEWAY: '' }, encoding: 'utf8' });
  assert.equal(r.status, 0, r.stderr);
  assert.ok(Number(r.stdout.trim()) >= 2, `the helpers made their folders while running (${r.stdout.trim()})`);
  assert.deepEqual(fs.readdirSync(work), [], 'left behind after the process ended');
});
