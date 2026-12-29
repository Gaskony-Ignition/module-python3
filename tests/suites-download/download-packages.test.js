// The bundled wheels against real pip, on the gateway whose Pythons the module downloads itself (x86-64 Linux here).
// Needs the network and fails without it. It puts the default Python back and removes what it installed.
const test = require('node:test');
const assert = require('node:assert/strict');
const env = require('../lib/env');
const { chromium, login, pageFetch, API, AUTH } = require('../lib/gateway');

const SAVED_DEFAULT = '/usr/local/bin/ignition/data/python3-integration/default-python.txt';

async function signIn() {
  const browser = await chromium.launch();
  const { page } = await login(browser, env.url, env.password);
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'packages' });
  const h = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
  const call = (method, path, body) => pageFetch(page, method, API + path, body, h);
  const post = async (path, body = {}) => {
    const r = await call('POST', path, body);
    assert.equal(r.json.success, true, path + ': ' + r.text);
    return r.json;
  };
  return { browser, call, post };
}

// Only the default is waited for: the Python the module downloaded at first start is listed only while it is the default.
async function restartedWithDefault(version) {
  await env.restart();
  const s = await signIn();
  try {
    await env.waitFor(async () => {
      const r = await s.call('GET', '/versions');
      return r.json && r.json.default === version;
    }, `Python ${version} as the default after the restart`, 180);
  } catch (e) {
    await s.browser.close();   // an open browser keeps the file running until its 900 s limit
    throw e;
  }
  return s;
}

function assertConsistent(python, imports) {
  const loaded = env.exec(`${python} -c 'import ${imports}'`);
  assert.equal(loaded.status, 0, `${python} cannot import ${imports}: ${loaded.out}`);
  const check = env.exec(`${python} -m pip check`);
  assert.equal(check.status, 0, `pip check for ${python}: ${check.out}`);
}

test('the data science bundle installs on the default Python and pip check is clean', async () => {
  const s = await signIn();
  try {
    const python = env.readFile(SAVED_DEFAULT).trim();
    await s.post('/packages/install/datascience');
    assertConsistent(python, 'numpy, pandas, matplotlib');
    await s.post('/packages/uninstall/datascience');
  } finally { await s.browser.close(); }
});

test('the web bundle installs into a 3.12 default and a second 3.11, each with wheels it can load', async () => {
  const firstStart = env.readFile(SAVED_DEFAULT).trim();
  let s = await signIn();
  let python311 = null;
  try {
    const python312 = (await s.post('/distributions/install', { version: '3.12' })).pythonPath;
    assert.equal(env.exec(`printf %s '${python312}' > ${SAVED_DEFAULT}`).status, 0);
    await s.browser.close();
    s = await restartedWithDefault('3.12');
    // the second 3.11 is one installed from the Versions page: the one downloaded at first start is not a second Python
    python311 = (await s.post('/distributions/install', { version: '3.11' })).pythonPath;

    const installed = await s.post('/packages/install/web');
    assert.doesNotMatch(installed.message, /could NOT/, installed.message);
    assertConsistent(python312, 'requests, charset_normalizer');
    assertConsistent(python311, 'requests, charset_normalizer');

    await s.post('/packages/uninstall/web');
  } finally {
    // while 3.12 is the default: the default's version cannot be uninstalled
    if (python311) await s.post('/distributions/uninstall', { version: '3.11' });
    env.exec(`printf %s '${firstStart}' > ${SAVED_DEFAULT}`);
    await s.browser.close();
    s = await restartedWithDefault('3.11');
    await s.post('/distributions/uninstall', { version: '3.12' });
    await s.browser.close();
  }
});
