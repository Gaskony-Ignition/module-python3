// Self-test of the release rig's certificate reading (no gateway, no Docker). It makes a throwaway self-signed certificate in a
// temporary folder, writes it in the four forms a module's certificates.p7b can take, and checks each gives the SHA-1 that
// openssl itself reports. Run: node --test tests/rig.fingerprint.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { fingerprintOf } = require('./rig');

const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'py3-fp-'));
test.after(() => fs.rmSync(dir, { recursive: true, force: true }));
const ossl = (...a) => { const r = spawnSync('openssl', a, { encoding: 'utf8', cwd: dir }); assert.equal(r.status, 0, r.stderr); return r.stdout; };
ossl('req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', 'k.pem', '-out', 'c.pem', '-subj', '/CN=rig-fingerprint-selftest', '-days', '1');
const expected = ossl('x509', '-in', 'c.pem', '-noout', '-fingerprint', '-sha1').trim().split('=')[1].replace(/:/g, '').toLowerCase();

test('PEM text with a CERTIFICATE block (the form a real signed module ships)', () => {
  assert.equal(fingerprintOf(fs.readFileSync(path.join(dir, 'c.pem'))), expected);
});
test('only the first certificate counts when there are several', () => {
  const pem = fs.readFileSync(path.join(dir, 'c.pem'), 'utf8');
  assert.equal(fingerprintOf(Buffer.from(pem + pem.replace(/[A-Za-z]/, 'Q'))), expected);
});
test('PEM PKCS7', () => {
  ossl('crl2pkcs7', '-nocrl', '-certfile', 'c.pem', '-out', 'p.pem');
  assert.match(fs.readFileSync(path.join(dir, 'p.pem'), 'utf8'), /BEGIN PKCS7/);
  assert.equal(fingerprintOf(fs.readFileSync(path.join(dir, 'p.pem'))), expected);
});
test('DER PKCS7', () => {
  ossl('crl2pkcs7', '-nocrl', '-certfile', 'c.pem', '-outform', 'DER', '-out', 'p.der');
  assert.equal(fingerprintOf(fs.readFileSync(path.join(dir, 'p.der'))), expected);
});
test('a bare DER X.509 certificate', () => {
  ossl('x509', '-in', 'c.pem', '-outform', 'DER', '-out', 'c.der');
  assert.equal(fingerprintOf(fs.readFileSync(path.join(dir, 'c.der'))), expected);
});
test('garbage is refused, not fingerprinted', () => {
  assert.throws(() => fingerprintOf(Buffer.from('not a certificate')), /no certificate could be read/);
});
test('an empty PY3_MODL is refused instead of falling back to the unsigned build', async () => {
  const r = spawnSync(process.execPath, ['-e', "require('./tests/rig').withGateway({ fn: async () => {} }).catch((e) => { console.log(e.message); process.exit(7); })"],
    { cwd: path.resolve(__dirname, '..'), env: { ...process.env, PY3_MODL: '' }, encoding: 'utf8' });
  assert.equal(r.status, 7, r.stdout + r.stderr);
  assert.match(r.stdout, /PY3_MODL is set but empty/);
});
