// The suites build Java helpers with javac and run one with java: an older JDK is named before anything starts, not at the
// first class it cannot read.
const { spawnSync } = require('node:child_process');

function requireJdk(major) {
  for (const tool of ['javac', 'java']) {
    const r = spawnSync(tool, ['-version'], { encoding: 'utf8' });
    const got = /(?:^javac |version ")(\d+)/m.exec(`${r.stdout || ''}${r.stderr || ''}`);
    if (!got || Number(got[1]) < major) {
      throw new Error(`this run needs a JDK ${major} or later on the PATH: ${tool} ${got ? `is JDK ${got[1]}` : 'is missing or gave no version'}`);
    }
  }
}

module.exports = { requireJdk };
