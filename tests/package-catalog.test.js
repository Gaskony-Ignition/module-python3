// Self-test (no gateway, no Docker): the package catalogue the gateway serves (packages.json) names the versions of the
// wheels bundled with the module. Run: node --test tests/package-catalog.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const resources = path.join(__dirname, '..', 'gateway', 'src', 'main', 'resources');
const catalogue = JSON.parse(fs.readFileSync(path.join(resources, 'packages.json'), 'utf8'));
const platforms = ['linux-x64', 'windows-x64'];

// "<distribution>-<version>" of a wheel file name, the distribution spelled as pip compares it
const release = (file) => {
  const [name, version] = file.split('-');
  return `${name.toLowerCase().replace(/[_.]/g, '-')}-${version}`;
};
const nameOf = (entry) => entry.slice(0, entry.lastIndexOf('-'));
const bundled = Object.fromEntries(platforms.map((p) => [p,
  fs.readdirSync(path.join(resources, 'python-packages', p)).filter((f) => f.endsWith('.whl'))]));
const listed = Object.values(catalogue).flatMap((b) => b.wheels);

test('every wheel the catalogue lists is bundled at that version', () => {
  const have = new Set(platforms.flatMap((p) => bundled[p].map(release)));
  assert.deepEqual(listed.map(release).filter((r) => !have.has(r)), [], 'listed but not bundled');
  for (const file of listed.filter((f) => !f.includes('{platform}'))) {
    for (const p of platforms) assert.ok(bundled[p].includes(file), `${file} is not in ${p}`);
  }
});

test('no size is written down: the gateway reads it from the bundled files', () => {
  assert.deepEqual(Object.keys(catalogue).filter((id) => 'sizeMb' in catalogue[id]), []);
});

test('every bundled wheel is listed at its version', () => {
  const want = new Set(listed.map(release));
  for (const p of platforms) {
    assert.deepEqual(bundled[p].map(release).filter((r) => !want.has(r)), [], `bundled for ${p} but not listed`);
  }
});

test('each bundle lists a wheel for each of its packages and states its main package version', () => {
  for (const [id, b] of Object.entries(catalogue)) {
    const names = b.wheels.map((f) => nameOf(release(f)));
    assert.deepEqual([...names].sort(), [...b.pipPackages].sort(), `${id}: wheels against pipPackages`);
    const main = b.wheels.find((f) => nameOf(release(f)) === b.importName);
    assert.equal(release(main), `${b.importName}-${b.version}`, `${id}: version`);
  }
});
