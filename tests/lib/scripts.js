// For the suites that change the scripts folder itself (links, swaps, the legacy index.json): a signed-in session over the
// REST routes, shell commands in the gateway container that must succeed, and putting the real folder back.
const assert = require('node:assert/strict');
const env = require('./env');
const { chromium, login, pageFetch, bare, API, AUTH } = require('./gateway');

const SCRIPTS = '/usr/local/bin/ignition/data/python3-integration/scripts';
const ORIG = `${SCRIPTS}.orig`;                              // where the real folder waits while a test is at SCRIPTS
const TARGETS = '/usr/local/bin/ignition/data/py3-links';    // what the test's links point at

async function session() {
  const browser = await chromium.launch();
  const { page } = await login(browser, env.url, env.password);
  const s = await pageFetch(page, 'POST', AUTH, { client_id: 'scripts-folder' });
  assert.equal(s.status, 200, s.text);
  const h = { Authorization: `Bearer ${s.json.api_token}`, 'X-CSRF-Token': s.json.token };
  const call = (m, p, b) => pageFetch(page, m, API + p, b, h);
  const save = (b) => call('POST', '/scripts/save', { description: '', ...b });
  const listing = async () => (await call('GET', '/scripts/list')).json.scripts
    .map((x) => (x.folderPath ? `${x.folderPath}/${x.name}` : x.name)).sort();
  const listed = (name) => env.waitFor(async () => (await listing()).includes(name), `${name} listed`);
  const empty = () => env.waitFor(async () => (await listing()).length === 0, 'an empty script list');
  // a save the gateway must refuse, with the reason it gives
  const refused = async (b, reason) => {
    const r = await save(b);
    assert.equal(r.json.success, false, r.text);
    assert.match(r.json.error, reason);
  };
  const saved = async (b) => { const r = await save(b); assert.equal(r.json.success, true, r.text); };
  return { browser, call, listing, listed, empty, refused, saved };
}

function sh(cmd) {
  const r = env.exec(cmd);
  assert.equal(r.status, 0, `${cmd}: ${r.out}`);
  return r.out;
}

async function restartAndSignIn() {
  await env.restart();
  await env.waitFor(async () => {
    try { return (await bare(env.url, 'GET', `${API}/version`)).status !== 404; } catch (e) { return false; }
  }, 'the module route after the restart', 180);
  return session();
}

const moveScriptsAside = () => sh(`rm -rf ${TARGETS} && mkdir -p ${TARGETS} && mv ${SCRIPTS} ${ORIG}`);
// Only removes what is at SCRIPTS once the real folder is safely aside (rm on a link removes the link, not its target).
const restoreScripts = () => sh(`if [ -d ${ORIG} ]; then rm -rf ${SCRIPTS} && mv ${ORIG} ${SCRIPTS}; fi; rm -rf ${TARGETS}`);
const point = (target) => sh(`rm -rf ${SCRIPTS} && ln -s ${target} ${SCRIPTS}`);
// The legacy single-file store, as an old version of the module left it; migrated when the module next starts.
const writeLegacyIndex = (entries) => sh(`echo ${Buffer.from(JSON.stringify(entries)).toString('base64')} | base64 -d > ${SCRIPTS}/index.json`);
// The keys of the entries the migration refused, from the file it keeps them in.
const refusedEntries = () => Object.keys(JSON.parse(sh(`cat ${SCRIPTS}/index.json.refused-*`))).sort();

module.exports = { SCRIPTS, ORIG, TARGETS, session, sh, restartAndSignIn, moveScriptsAside, restoreScripts, point, writeLegacyIndex, refusedEntries };
