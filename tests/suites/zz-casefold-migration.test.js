// The legacy index.json migration on a case-insensitive file system (CaseFold, ciopfs mounted by the rig, as on Windows or
// macOS). It restarts the main gateway, so its name keeps it the last file run.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { SCRIPTS, sh, restartAndSignIn, writeLegacyIndex, refusedEntries } = require('../lib/scripts');

const CASEFOLD = process.env.PY3_CASEFOLD === '1';

test('at start on a case-insensitive file system, a legacy entry joins the folder as it is spelt and never replaces a script in another case', { skip: CASEFOLD ? false : 'needs ciopfs and FUSE on the host running the rig (PY3_CASEFOLD unset)' }, async () => {
  sh(`mkdir ${SCRIPTS}/CaseFold/MgAlpha && printf 'result = 1' > ${SCRIPTS}/CaseFold/MgAlpha/One.py`);
  writeLegacyIndex({
    taken: { name: 'one', folderPath: 'CaseFold/mgalpha', code: 'result = 9' },
    joins: { name: 'two', folderPath: 'casefold/MGALPHA', code: 'result = 2' },
  });
  let s;
  try {
    s = await restartAndSignIn();
    await s.listed('CaseFold/MgAlpha/two');
    assert.deepEqual(refusedEntries(), ['taken']);
    assert.equal(env.readFile(`${SCRIPTS}/CaseFold/MgAlpha/One.py`), 'result = 1');
    assert.equal(sh(`ls ${SCRIPTS} | grep -ci '^casefold$'`).trim(), '1', 'no second CaseFold folder');
    assert.deepEqual((await s.listing()).filter((n) => /^casefold/i.test(n)), ['CaseFold/MgAlpha/One', 'CaseFold/MgAlpha/two']);
  } finally {
    sh(`rm -rf ${SCRIPTS}/CaseFold/MgAlpha ${SCRIPTS}/index.json*`);
    if (s) await s.browser.close();
  }
});
