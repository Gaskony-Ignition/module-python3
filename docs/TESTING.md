# Testing

Three layers. Only the live layer counts as coverage of an action: a test that does the action on a real gateway or
in a real browser page and checks the result where it lands (a file on disk, a return value, an audit record, a
response body).

## Suites

| Suite | Command |
| --- | --- |
| Live | `cd tests && npm ci && npx playwright install chromium && cd .. && ./gradlew assemble && node tests/run.js` |
| Unit | `./gradlew --no-daemon test --rerun-tasks` |
| Web | `cd web-ui && npm test` |
| Rig | `node --test tests/rig.fingerprint.test.js` |
| Release | `PY3_MODL=$(ls build/Python3-*.modl \| grep -v unsigned) node tests/run.js` |

Live: a throwaway Ignition 8.3.10 gateway in Docker with the module installed and a real browser (Playwright, 1366x640); needs Docker, Node 22, and Java 17+ for the build.
Unit: JUnit 5, Mockito and AssertJ for the gateway and Designer; needs Java and `python3` on the PATH for the pool tests.
Web: Vitest for the gateway page; needs Node. Rig: the release rig's certificate reading, no gateway. Release: the signed module (see below).

`node tests/run.js` runs three gateways one after the other (the main one; one with no Python and no network; one with no Python configured that downloads its own and restarts)
and removes its containers when it ends, pass or fail. It takes about 15 minutes. `TEST_FILE=rest.test.js` (a
comma-separated list) runs some files; `TEST_PATTERN=<regex>` some tests. A gateway trial lasts two hours.

Exit code: 0 all passed and none skipped, 1 a test failed, 3 all that ran passed but some were skipped.

The main suite **fails, not skips**, on a machine with no network and no host Python (the gateway then has no Python at all). `tests/suites-download/` runs on a third gateway with no Python configured, so the module downloads its own at first start and then restarts; it needs the network and fails without it. A release run needs the network (containers reaching github.com and pypi.org, or `PY3_RIG_PROXY`). Without it the tests listed above are skipped, exit code is 3, and what they check is unverified.

Optional environment: `PY3_RIG_HOST_PYTHON=<dir with bin/python3>` mounts a Python into the container and points
the module at it, for machines whose containers cannot reach GitHub. `PY3_RIG_PROXY` and `PY3_RIG_CA` run the
container on the host network with an HTTP proxy and its CA, for machines that only have a proxy. Tests that need
the internet (PyPI search, installing a Python) are marked and **skipped, and reported as skipped, when the gateway
cannot reach it**; set `PY3_RIG_NETWORK=1` when containers have direct internet.

**A run that skips tests is not a pass, and is not a release run.** `node tests/run.js` ends with a `NOT A RELEASE RUN:` list of every skipped test and exits
with code 3 (not 0). On a gateway that cannot reach the internet these are not run, so these actions are unverified:
`GET /packages/search-pypi` and `GET /packages/pypi-info/{name}`; `POST /distributions/install` and `/distributions/uninstall`
(including the new pool starting at once, a script choosing its Python, the default staying put); Web page: PyPI search box,
Python Versions install and uninstall; and the restart test in `tests/suites-download/` (it fails, not skips, without the network).

The gateway's decision on who may use the Designer and Vision RPC (`Python3RpcHandler`) cannot be exercised by a live suite
here, since a Designer or Vision session cannot be opened; it is covered by `RpcRoleGateTest.java` with the session supplied.

Live suites: `tests/suites/` (project scripts, REST, permissions, web page), `tests/suites-download/` (restart with the module's own downloaded Python) and `tests/suites-offline/`
(first hour with no Python and no network). `tests/fixtures/project.js` builds the Ignition project the scripts run
in: a Perspective page with one button per function, a gateway timer script and a tag-change script.

Unit suite counts and coverage numbers are in [CODE_COVERAGE.md](CODE_COVERAGE.md).

### Release run: the signed module

`PY3_MODL=/abs/path/Python3-x.y.z.modl node tests/run.js` runs the whole suite against the **signed** release file instead of `build/`'s
unsigned one. The rig refuses a file without `certificates.p7b` and `signatures.properties`, starts every gateway **without**
`-Dignition.allowunsignedmodules`, and does not click through the commissioning page (a signed module has no Trust step). It puts
the file in `data/var/ignition/modl/`, adds an entry to `data/modules.json` keyed by the module id (`filename`, `onStartup`,
`certFingerprint` = SHA-1 of the DER of the first certificate in `certificates.p7b`, and `licenseAgreementHash` = CRC-32 of the
licence file when `module.xml` names one), restarts, waits for `ContextStatus=RUNNING` on `/system/gwinfo` and for the module's
route to answer, and fails if it does not (quarantined or refused). The module's `certificates.p7b` may be PEM text with certificate blocks (what a real signed module ships), PEM PKCS7, DER PKCS7 or one DER X.509; all four are read (`node --test tests/rig.fingerprint.test.js` checks each against `openssl`, using a throwaway certificate made in a temporary folder and discarded; nothing is signed). An empty `PY3_MODL` is refused, not treated as unset. Status: the refusal of an unsigned file was run; the signed
path has **not** been run, because this sandbox has no signing key and one was not made (the project rule is to build unsigned
here). Run it once on the signed file before relying on it, as a non-root user.

### Pictures

`node tests/screenshots.js` recaptures the four gateway-page pictures in `docs/images` (dashboard, IDE, script library, Diagnostics) from a
throwaway gateway running the built module (`./gradlew assemble` first; same environment variables as `run.js`). The `designer-*.png`
pictures need a real Designer and are made by hand.

## Which callers may replace a script

A save that names no flag replaces the script at that folder and name; that is the documented contract of `POST /scripts/save`
for a caller that means it (an author role). Every button and menu item that could replace one by accident uses something safer:

| Caller | May it replace? | Why / what guards it |
| --- | --- | --- |
| REST `POST /scripts/save` with no flag | yes | the contract for scripts and integrations; an author role |
| REST with `createOnly` | never | 409 when the folder and name (any case) are taken |
| REST with `expectedHash` | only if unchanged | 409 if someone saved since, or the script is gone |
| REST with `previousPath` | the one named | a rename or move; 409 onto an existing script |
| RPC `createScript` / `saveLoadedScript` / `saveScript` | as the three REST forms above | same gateway code |
| Web: IDE Save | the loaded script | sends `expectedHash`; stale: confirm overwrite; gone: refused with a message |
| Web: IDE Save As, Scripts New Script, Import .py | never | `createOnly`; Import offers an explicit **Replace the existing script** |
| Web: Scripts detail edit | the open script | `expectedHash`; stale: confirm overwrite |
| Web: rename, move | the one renamed or moved | `previousPath`; 409 onto an existing script |
| Designer: Console Save | the loaded script | `saveLoadedScript` with the hash it loaded; stale: Reload / Overwrite / Cancel; gone: refused |
| Designer: Console Save As, New Script, New Folder | never | `createScript` |
| Designer: Project Browser rename, move, folder rename | the one renamed or moved | `previousPath`; clashes in a folder rename refused first |

## Action inventory

170 actions, one row each; 129 covered by a live test, 41 uncovered. A covered row names the test file. The
uncovered rows are the Designer's Swing actions, the Designer and Vision RPC paths (they need a Designer or Vision session, which
this environment cannot run) and two background jobs; their unit tests are named in the row where there are any.

| Action | Surface | Test | Suite |
| --- | --- | --- | --- |
| POST /auth/session (issue session token) | Gateway REST | `tests/suites/rest.test.js` (issues a token); `tests/suites/permissions.test.js` (refuses a user without a role, 403) | Live |
| POST /api/v1/exec | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/eval | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/call-module | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/call-script | Gateway REST | `tests/suites/rest.test.js`; `tests/suites/permissions.test.js` (role) | Live |
| POST /api/v1/check-syntax | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/completions | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/example | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/version | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/pool-stats | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/pool-size | Gateway REST | `tests/suites/rest.test.js` (resize, out of range); `tests/suites/permissions.test.js` (role) | Live |
| GET /api/v1/health | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/status | Gateway REST | `tests/suites/rest.test.js`; `tests/suites-offline/offline-status.test.js` (failed state with reason and fix) | Live |
| GET /api/v1/versions | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/diagnostics | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/metrics | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/gateway-impact | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/metrics/script-metrics | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/monitoring/metrics | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/logs | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/scripts/save | Gateway REST | `tests/suites/rest.test.js`; `tests/suites/permissions.test.js` (role) | Live |
| GET /api/v1/scripts/load/{name} | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/scripts/list | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/scripts/delete/{name} | Gateway REST | `tests/suites/rest.test.js`; `tests/suites/permissions.test.js` | Live |
| GET /api/v1/scripts/available | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/packages/catalog | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/packages/status | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/packages/install/:name | Gateway REST | `tests/suites/rest.test.js` (bundled wheels) | Live |
| POST /api/v1/packages/uninstall/:name | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/packages/verify | Gateway REST | `tests/suites/rest.test.js` | Live |
| GET /api/v1/packages/search-pypi | Gateway REST | `tests/suites/rest.test.js` (real pypi.org, needs network) | Live |
| GET /api/v1/packages/pypi-info/{name} | Gateway REST | `tests/suites/rest.test.js` (needs network) | Live |
| GET /api/v1/distributions | Gateway REST | `tests/suites/rest.test.js` | Live |
| POST /api/v1/distributions/install | Gateway REST | `tests/suites/rest.test.js` (3.12 over the network); `tests/suites-download/restart.test.js` | Live |
| POST /api/v1/distributions/uninstall | Gateway REST | `tests/suites/rest.test.js` | Live |
| Removed routes (prometheus, circuit-breaker, alerts, historical) answer 404; admin key and X-Python3-Admin-Key open nothing; standalone.html is gone | Gateway REST | `tests/suites/rest.test.js` | Live |
| Every route refuses a caller with no credentials | Gateway REST | `tests/suites/rest.test.js` | Live |
| system.python3.exec() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): Exec, ExecVars, ExecError) | Live |
| system.python3.eval() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): Eval, EvalVars) | Live |
| system.python3.callModule() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): CallModule) | Live |
| system.python3.callScript() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): CallScript, CallScriptKw, CallScriptVersion, CallScriptBadVersion, CallScriptMissing; also from a gateway timer and a tag-change script) | Live |
| system.python3.getVersion() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetVersion) | Live |
| system.python3.getPoolStats() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetPoolStats) | Live |
| system.python3.isAvailable() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): IsAvailable) | Live |
| system.python3.example() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): Example) | Live |
| system.python3.getDistributionInfo() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetDistributionInfo) | Live |
| system.python3.getAvailableScripts() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetAvailableScripts) | Live |
| system.python3.getExecutionStats() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetExecutionStats) | Live |
| system.python3.resizePool() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live |
| system.python3.checkSyntax() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live |
| system.python3.getCompletions() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live |
| system.python3.getAvailableVersions() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live |
| system.python3.getDefaultVersion() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live |
| system.python3.callScript() writes an audit event | Script function | `tests/suites/project-scripts.test.js` | Live |
| system.python3.* from the Designer Script Console and Vision client scripts (Python3ClientFunctions, ClientHook, DesignerHook.initializeScriptManager, Python3Rpc.scriptingCall) | Designer / Vision client | uncovered (needs a Designer or Vision client session; unit: ClientFunctionsJsonTest.java covers the JSON each way) |  |
| Python3Rpc.listScripts | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.loadScript | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.saveScript | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.deleteScript | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.exec | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.eval | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getVersion | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getPoolStats | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.health | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getDiagnostics | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getModuleLogs | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getGatewayImpact | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getVersions | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getDistributions | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getPackageCatalog | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.checkSyntax | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.getCompletions | RPC | uncovered (needs a Designer session; unit: Python3RpcHandlerTest.java) |  |
| Python3Rpc.createScript | RPC | uncovered (needs a Designer session; unit: RpcRoleGateTest.java, ScriptIdentityTest.java) |  |
| Python3Rpc.saveLoadedScript | RPC | uncovered (needs a Designer session; unit: ScriptIdentityTest.java, ConsoleScriptPathTest.java) |  |
| Python3Rpc.scriptingCall | RPC | uncovered (needs a Designer or Vision session) |  |
| Dashboard: Python status card (found / not found, where, why, fix) | Web page | `tests/suites/web-ui.test.js`; `tests/suites-offline/offline-status.test.js` | Live |
| Sidebar: open Dashboard | Web page | `tests/suites/web-ui.test.js` (the page opens on it) | Live |
| Sidebar: open IDE | Web page | `tests/suites/web-ui.test.js` | Live |
| Sidebar: open Scripts | Web page | `tests/suites/web-ui.test.js` | Live |
| Sidebar: open Python Versions | Web page | `tests/suites/web-ui.test.js` | Live |
| Sidebar: open Packages | Web page | `tests/suites/web-ui.test.js` | Live |
| Sidebar: open Diagnostics | Web page | `tests/suites/web-ui.test.js` | Live |
| Sidebar: open Logs | Web page | `tests/suites/web-ui.test.js` | Live |
| Sidebar: unsaved-changes marker on IDE | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: edit code | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: Run (button and Ctrl+Enter) | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: Save | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: Save As (dialog with name, folder, description; a name already there is refused) | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: Ctrl+S | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: Clear (asks first) | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: open saved script menu / load script | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: unsaved marker in the editor bar | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: code kept when switching views | Web page | `tests/suites/web-ui.test.js` | Live |
| IDE: autocomplete (Ctrl+Space) | Web page | `tests/suites/web-ui.test.js` | Live |
| Scripts tree: delete script | Web page | `tests/suites/web-ui.test.js` | Live |
| Python Versions: Install a version | Web page | `tests/suites/web-ui.test.js` (needs network) | Live |
| Python Versions: Uninstall a version | Web page | `tests/suites/web-ui.test.js` (needs network) | Live |
| Packages: Install a catalog package | Web page | `tests/suites/web-ui.test.js` | Live |
| Packages: Uninstall a package | Web page | `tests/suites/web-ui.test.js` | Live |
| Packages: PyPI search box | Web page | `tests/suites/web-ui.test.js` (needs network) | Live |
| Role banner: signed in but refused a token | Web page | `tests/suites-offline/offline-status.test.js` | Live |
| Diagnostics: open (live module log) | Web page | `tests/suites/web-ui.test.js` | Live |
| Logs view: open | Web page | `tests/suites/web-ui.test.js` | Live |
| Sidebar: collapse / expand | Web page | `tests/suites/web-pages.test.js` | Live |
| Dashboard: Refresh | Web page | `tests/suites/web-pages.test.js` | Live |
| Dashboard: Open IDE | Web page | `tests/suites/web-pages.test.js` | Live |
| Dashboard: Manage Packages | Web page | `tests/suites/web-pages.test.js` | Live |
| IDE: choose Python version | Web page | `tests/suites/web-pages.test.js` | Live |
| IDE: toggle split layout | Web page | `tests/suites/web-pages.test.js` | Live |
| IDE: Output / Errors tabs | Web page | `tests/suites/web-pages.test.js` | Live |
| IDE: clear output | Web page | `tests/suites/web-pages.test.js` | Live |
| Scripts: Refresh | Web page | `tests/suites/web-scripts.test.js` | Live |
| Scripts: Import .py (modal): import, taken name refused, Replace | Web page | `tests/suites/web-ui.test.js` | Live |
| Scripts: New Folder | Web page | `tests/suites/web-scripts.test.js` | Live |
| Scripts: New Script (a new name creates the file; an existing name is refused and the script is untouched) | Web page | `tests/suites/web-ui.test.js` | Live |
| Scripts tree: select script | Web page | `tests/suites/web-scripts.test.js` | Live |
| Scripts tree: filter | Web page | `tests/suites/web-scripts.test.js` | Live |
| Scripts tree: refresh | Web page | `tests/suites/web-scripts.test.js` | Live |
| Scripts tree: expand / collapse folder | Web page | `tests/suites/web-scripts.test.js` | Live |
| Scripts tree: rename script | Web page | `tests/suites/web-scripts.test.js` | Live |
| Scripts tree: move script to folder | Web page | `tests/suites/web-scripts.test.js` | Live |
| Script detail: Copy | Web page | `tests/suites/web-scripts.test.js` | Live |
| Script detail: Export | Web page | `tests/suites/web-scripts.test.js` | Live |
| Script detail: Edit | Web page | `tests/suites/web-scripts.test.js` | Live |
| Script detail: Cancel edit | Web page | `tests/suites/web-scripts.test.js` | Live |
| Script detail: Save | Web page | `tests/suites/web-scripts.test.js` | Live |
| Python Versions: Refresh | Web page | `tests/suites/web-pages.test.js` | Live |
| Packages: Verify all | Web page | `tests/suites/web-pages.test.js` | Live |
| Packages: Install package (modal: name, version constraint, Use latest, Install, Cancel) | Web page | `tests/suites/web-pages.test.js` | Live |
| Packages: Refresh | Web page | `tests/suites/web-pages.test.js` | Live |
| Packages: Installed / Search tabs (Search tab is used by the PyPI test) | Web page | `tests/suites/web-pages.test.js` | Live |
| Packages: filter installed list | Web page | `tests/suites/web-pages.test.js` | Live |
| Packages: PyPI result expand, pick version | Web page | `tests/suites/web-pages.test.js` | Live |
| Packages: PyPI Install | Web page | `tests/suites/web-pages.test.js` | Live |
| Diagnostics: Refresh | Web page | `tests/suites/web-pages.test.js` | Live |
| Diagnostics: raw data expand / collapse | Web page | `tests/suites/web-pages.test.js` | Live |
| Diagnostics: log level filter | Web page | `tests/suites/web-pages.test.js` | Live |
| Diagnostics: pause log | Web page | `tests/suites/web-pages.test.js` | Live |
| Diagnostics: auto-scroll log | Web page | `tests/suites/web-pages.test.js` | Live |
| Diagnostics: edit pool size | Web page | `tests/suites/web-pages.test.js` | Live |
| Logs view: level, filter, pause, auto-scroll, refresh, load more | Web page | `tests/suites/web-pages.test.js` | Live |
| Toast: close | Web page | `tests/suites/web-pages.test.js` | Live |
| Error boundary: reset | Web page | `tests/suites/web-pages.test.js` | Live |
| Login prompt when the gateway rejects the session | Web page | `tests/suites/web-pages.test.js` | Live |
| Tools menu: open Python 3 Script Console | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Run (button, Ctrl+Enter) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Python version selector | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Load (Ctrl+O) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Save (Ctrl+S) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Save As | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Clear (Ctrl+L) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Diagnostics | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Split | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Help | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Theme toggle | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Find / Replace (Ctrl+F) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Autocomplete (Ctrl+Space) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Script Console: Syntax check while typing | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Diagnostics dialog: Diagnostics and Environment tabs, log filters, refresh | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Project Browser: Python 3 Scripts node (New Script, New Folder, Refresh, Open Script Console, load tree) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Project Browser: folder node (New Script, New Folder, Rename, Delete) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Project Browser: script node (Open, Rename, Delete, Export, Copy Name) | Designer | uncovered (Swing; cannot be driven in this environment) |  |
| Process pool health check (every 30 s, replaces dead executors) | Background job | `tests/suites/rest.test.js` (an execution killed by the CPU limit is replaced and the pool serves again) | Live |
| Per-execution CPU limit | Background job | `tests/suites/rest.test.js` | Live |
| Script repository file watcher (hot-reload of dropped .py files) | Background job | `tests/suites/project-scripts.test.js` (scripts dropped into the folder are called) | Live |
| Deferred startup: pool spawn and Jedi auto-install | Background job | `tests/suites/rest.test.js` (completions on a fresh gateway) | Live |
| Audit log writer (one JSON object per line) | Background job | `tests/suites/project-scripts.test.js` | Live |
| Installed Python's pool starts on install, stops on uninstall; default unchanged after restart | Background job | `tests/suites/rest.test.js`; `tests/suites-download/restart.test.js` | Live |
| CSRF token expiry (refused after `ignition.python3.csrf.expiry.seconds`, removed by the cleanup) | Background job | `tests/suites-download/csrf-expiry.test.js` | Live |
| Executor timeout watchdog (a run past `ignition.python3.exec.timeout.seconds` is stopped and the pool recovers) | Background job | `tests/suites/exec-timeout.test.js` | Live |

## Not run here: the Designer and the Vision client

**Vision client.** No headless Vision client was run. A Vision client is launched from the gateway's Vision client
launcher (a Java download that opens a window), so it needs a display and the launcher, neither of which the rig sets up;
I did not build that. So every Vision row is uncovered and the Vision hook has never been started in a client. The
gateway-side role rule for Vision callers is covered by `RpcRoleGateTest.java` only. The module declares a dependency on
the Vision module for the client scope (`moduleDependencies` in `build.gradle.kts`).

**Designer: awaiting the designer-drive run (by the reviewer, on the signed build; the live suites cannot drive a Designer). Every Designer row below is uncovered until then. Steps (Tools menu, Script Console):**
1. Open **Tools -> Python 3 Script Console**. In the Designer's own Script Console run
   `system.python3.callScript("Fixture/add", [20, 22])` (after saving a script `Fixture/add` with `result = args[0] + args[1]`
   from the web page). Expect `42.0`. Run `system.python3.exec("result = 6 * 7")`, `eval("6 * 7")`, and
   `callModule("math", "sqrt", [1764])`; each should return `42.0`. Check the tooltips for `system.python3.` show the hints.
2. In the module's console, load a script that was saved on the web page in a folder with a Python version
   (`Reports/Daily`, version 3.12, description "x"), change one line and **Save**. In the gateway container check
   `data/python3-integration/scripts/Reports/Daily/<name>.meta.json`: `pythonVersion` is still `3.12`, the description is still `x`, and
   there is no copy of the script at the top level.
3. Save As a new foldered script, then right-click it in the Project Browser, **Rename**, and confirm the renamed script's
   `.meta.json` keeps `pythonVersion`.
4. **Same name in two places**. From the web page save `report` at the top level
   (`result = "top"`), `report` in folder `Weekly` (`result = "weekly"`), and `__init__` in folders `Alpha` and `Beta`.
   In the Project Browser open `Weekly/report` in the Console (the bar says `Script: Weekly/report`), change it, **Save**:
   `Weekly/report.py` on the gateway has the edit and the top-level `report.py` still says `top`. Open the top-level `report`,
   edit, Save: only it changes. Open `Alpha/__init__`, edit, Save: `Alpha/__init__.py` changed, `Beta/__init__.py` did not, and
   no top-level `__init__.py` appeared. The Console's **Load** list shows `Weekly/report` and `report` as separate entries.
   Rename `Weekly/report` in the Project Browser: the top-level `report` stays. Rename the folder `Alpha`: `Beta/__init__.py`
   stays. Delete `Beta/__init__` from the Project Browser: `Alpha/...` stays. Save As `report` at the top level while
   `Report` already exists there: the Console shows a dialog with the refusal (not "Saved").
   Folder rename: with `Alpha/__init__` and `Beta/__init__` present, rename folder `Alpha` to `Beta`: a dialog names
   `Beta/__init__` and nothing moved (both folders still hold their scripts). Rename `report` to `Report` in the Project
   Browser: one script remains, shown as `Report`. Rename folder `Alpha` to `alpha` (case only): on the gateway
   (`ls data/python3-integration/scripts`) there is one folder, `alpha`, holding every script that was in `Alpha`.
   **Refusals are shown.** In the Project Browser: New Script with a name that exists in that folder, New Folder with a folder
   that exists, rename a script to a name already used in its folder, delete a script with the gateway stopped or your role
   removed: each shows a dialog with the gateway's reason; the existing script is unchanged. Console Save As onto an existing
   name shows a dialog and changes nothing. Open `Weekly/report` in the Console, rename it in the Project Browser, then press
   **Save** in the Console: a dialog says it is no longer there and nothing is written (the old script does not come back);
   delete it and Save: the same.
5. Sign in to the Designer as a user with no author role: saving and deleting must be refused with the message naming the roles.

**Designer RPC with a real signed-in session: awaiting the Designer run.** The RPC role gate reads the roles from the
session's `ClientReqSession.User` (what Ignition 8.3 stores at login). `RpcRoleGateTest` runs that real read against a
mocked `User`; a live check needs a Designer or Vision session, which the rig cannot open without a Designer, so
steps 2 to 5 above (an Administrator's Designer save, rename and delete work; a user with no author role is refused) are
the live check and have not been run.
