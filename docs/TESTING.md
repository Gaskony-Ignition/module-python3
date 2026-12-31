# Testing

Three layers. Only the live layer counts as coverage of an action: a test that does the action on a real gateway or
in a real browser page and checks the result where it lands (a file on disk, a return value, an audit record, a
response body).

## Suites

| Suite | Command |
| --- | --- |
| Live | `cd tests && npm ci && npx playwright install chromium && cd .. && export PY3_MODL=build/Python3-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts).modl && test -f "$PY3_MODL" && node tests/run.js` |
| Live2027 | `cd tests && npm ci && npx playwright install chromium && cd .. && export PY3_MODL=build/Python3-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts)-ignition2027.modl && test -f "$PY3_MODL" && IGNITION_IMAGE=inductiveautomation/ignition:2027.2.0-beta5 node tests/run.js` |
| Unit | `./gradlew --no-daemon test --rerun-tasks` |
| Web | `cd web-ui && npm test` |
| Rig | `node --test tests/rig.fingerprint.test.js tests/rig.tmp.test.js tests/package-catalog.test.js` |
| Designer | `export PY3_MODL=build/Python3-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts).modl && test -f "$PY3_MODL" && node tests/designer.js` |
| Vision | `export PY3_MODL=build/Python3-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts).modl && test -f "$PY3_MODL" && node tests/vision.js` |
| Designer2027 | `export PY3_MODL=build/Python3-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts)-ignition2027.modl && test -f "$PY3_MODL" && IGNITION_IMAGE=inductiveautomation/ignition:2027.2.0-beta5 node tests/designer.js` |
| Vision2027 | `export PY3_MODL=build/Python3-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts)-ignition2027.modl && test -f "$PY3_MODL" && IGNITION_IMAGE=inductiveautomation/ignition:2027.2.0-beta5 node tests/vision.js` |

Live, Designer and Vision, and their 2027 rows, install the signed module in `build/` (the release run, see below), so a pass is a pass on the file that ships; each command names the one signed file for the version in `build.gradle.kts` (`Python3-<version>.modl`; Live2027, Designer2027 and Vision2027 `Python3-<version>-ignition2027.modl`), so an older version's file, the 2027 file and the `.unsigned.modl` twin left in `build/` are never picked, and `test -f` makes the command exit non-zero before anything runs when that file is not there. For a quick run on an unsigned build, leave `PY3_MODL` out after `./gradlew assemble`; that run is not recorded.

Live: a throwaway Ignition 8.3.10 gateway in Docker with the module installed and a real browser (Playwright, 1366x640); needs Docker and Node 22.
Unit: JUnit 5, Mockito and AssertJ for the gateway and Designer; needs Java and `python3` on the PATH for the pool tests. `SourceEncodingTest` reads the compiled
Designer and common classes and fails if a non-ASCII literal (the console's U+25B6 run header) was compiled as U+FFFD, as it is when the build loses its
UTF-8 source encoding on a host with no UTF-8 locale.
Web: Vitest for the gateway page; needs Node. Rig: the release rig's certificate reading, its temporary folders, and the package catalogue against the bundled wheels, no gateway. Vision: a real
8.3.10 Vision client of the fixture project, in the Designer suite's container (see below); the same requirements as Designer. Designer: the real 8.3.10 Designer in a
container, signed in to a throwaway gateway and driven by X input (see below); needs Docker, Node 22, a JDK 17+, Xvfb, xdotool, xclip,
wmctrl and openbox.

Live2027 is the same run as Live on Ignition 2027.2.0-beta5 (Java 25) with the 2027 file. Ignition 2027 is a beta
(pre-release) from Inductive Automation. The 5.0.2 code passed the three 2027 suites and the refusal check on 2027.2.0-beta5; the
released 5.0.2 2027 file itself was run on 2027.2.0-beta4. The same code builds one file per Ignition
version: `./gradlew assemble` makes `Python3-<version>.modl` (requires 8.3.0) and `./gradlew assemble -Ptarget2027` makes
`Python3-<version>-ignition2027.modl` (requires 2027.2.0; `-Ptarget2027=false` makes the 8.3 file). The two differ only in
`module.xml`'s `requiredIgnitionVersion`. `IGNITION_IMAGE` names the gateway image (unset: `inductiveautomation/ignition:8.3.10`); a
2027 image gets the 2027 file, any other the 8.3 file. Before a container starts the rig reads `requiredIgnitionVersion` from the file
it is about to install (`PY3_MODL` too) and stops if it is not the image's major version; after the install it reads the module's row
on the gateway's Modules page (`/app/platform/system/modules` on both) and stops unless it says `ACTIVE`. Every action below marked
Live runs in Live2027 as well.

Designer2027 and Vision2027 are `tests/designer.js` and `tests/vision.js`, the same checks, on 2027.2.0-beta5 with the 2027
file: the Designer and Vision client container is built from the image `IGNITION_IMAGE` names (`py3-designer:<tag>`), so its
launch client and Java runtime are that gateway's. Vision2027 needs a JDK 25 or later on the PATH (the gateway's jars, which
`tests/vision-rpc` is built against, are Java 25 class files).

`node tests/refusal.js` installs the 2027 file on 8.3.10, and `IGNITION_IMAGE=inductiveautomation/ignition:2027.2.0-beta5 node tests/refusal.js`
the 8.3 file on 2027 (`PY3_MODL` for a signed file, which must be the other version's). Each passes (exit 0) only if the module is not
running (its route answers 404 and its Modules row is not `ACTIVE`) and the gateway's log says `Module "Python 3 Integration" requires
Ignition ... is not compatible with Ignition ...`.

`node tests/run.js` runs three gateways one after the other (the main one; one with no Python and no network; one with no Python configured that downloads its own and restarts)
and removes its containers when it ends, pass or fail. It takes about 15 minutes. `TEST_FILE=rest.test.js` (a
comma-separated list) runs some files; `TEST_PATTERN=<regex>` some tests. A gateway trial lasts two hours.

Exit code: 0 all passed and none skipped, 1 a test failed, 3 all that ran passed but some were skipped.

Counts: Live 116 tests (main gateway 106, offline 3, download 7). Unit 788. Web 53. Rig 12. Designer 21. Vision 3.

The main suite **fails, not skips**, on a machine with no network and no host Python (the gateway then has no Python at all). `tests/suites-download/` runs on a third gateway with no Python configured, so the module downloads its own at first start and then restarts; it needs the network and fails without it. A release run needs the network (containers reaching github.com and pypi.org, or `PY3_RIG_PROXY`). Without it the tests listed above are skipped, exit code is 3, and what they check is unverified.

Optional environment: `PY3_RIG_HOST_PYTHON=<dir with bin/python3>` mounts a Python into the container and points
the module at it, for machines whose containers cannot reach GitHub. `PY3_RIG_PROXY` and `PY3_RIG_CA` run the
container on the host network with an HTTP proxy and its CA, for machines that only have a proxy. Tests that need
the internet (PyPI search, installing a Python) are marked and **skipped, and reported as skipped, when the gateway
cannot reach it**; set `PY3_RIG_NETWORK=1` when containers have direct internet.

Case-insensitive file system: when the host running the rig has `ciopfs` and `/dev/fuse` (run as root, or with
`user_allow_other` in `/etc/fuse.conf`), the main gateway gets `scripts/CaseFold` on a case-insensitive, case-preserving mount,
as a Windows or macOS gateway's disk is; a REST test renames a folder there by case only, and `zz-casefold-migration.test.js`
migrates a legacy `index.json` into it (it restarts the gateway, so it runs last). Without them those two tests are
skipped and reported.

**A run that skips tests is not a pass, and is not a release run.** `node tests/run.js` ends with a `NOT A RELEASE RUN:` list of every skipped test and exits
with code 3 (not 0). On a gateway that cannot reach the internet these are not run, so these actions are unverified:
`GET /packages/search-pypi` and `GET /packages/pypi-info/{name}`; `POST /distributions/install` and `/distributions/uninstall`
(including the new pool starting at once, a script choosing its Python, the default staying put); Web page: PyPI search box,
Python Versions install and uninstall; and the restart and bundle tests in `tests/suites-download/` (they fail, not skip, without the network).

The gateway's decision on who may use the module RPC (`Python3RpcHandler`) is exercised live for an administrator's Designer
session by the Designer suite, and for an administrator's Vision client session by the Vision suite. A refused session (a
Designer or Vision user with no author role, or a client session with no signed-in user) is covered by `RpcRoleGateTest.java`
only, with the session supplied. The Vision suite checks live that a client that has not signed in, or has signed out, has no
session the RPC route accepts.

Live suites: `tests/suites/` (project scripts, REST, permissions, web page), `tests/suites-download/` (restart and the bundled wheels, with the module's own downloaded Pythons) and `tests/suites-offline/`
(first hour with no Python and no network). `tests/fixtures/project.js` builds the Ignition project the scripts run
in: a Perspective page with one button per function, a gateway timer script, a tag-change script and a Vision client startup script.

Unit suite counts and coverage numbers are in [CODE_COVERAGE.md](CODE_COVERAGE.md).

### Release run: the signed module

`PY3_MODL=/abs/path/Python3-x.y.z.modl node tests/run.js` runs the whole suite against the **signed** release file instead of `build/`'s
unsigned one. The rig refuses a file without `certificates.p7b` and `signatures.properties`, starts every gateway **without**
`-Dignition.allowunsignedmodules`, and does not click through the commissioning page (a signed module has no Trust step). It puts
the file in `data/var/ignition/modl/`, adds an entry to `data/modules.json` keyed by the module id (`filename`, `onStartup`,
`certFingerprint` = SHA-1 of the DER of the first certificate in `certificates.p7b`, and `licenseAgreementHash` = CRC-32 of the
licence file when `module.xml` names one), restarts, waits for `ContextStatus=RUNNING` on `/system/gwinfo` and for the module's
route to answer, and fails if it does not (quarantined or refused). The module's `certificates.p7b` may be PEM text with certificate blocks (what a real signed module ships), PEM PKCS7, DER PKCS7 or one DER X.509; all four are read (`node --test tests/rig.fingerprint.test.js` checks each against `openssl`, using a throwaway certificate made in a temporary folder and discarded; nothing is signed). An empty `PY3_MODL` is refused, not treated as unset. The rig reads any signing key the same way: a file signed with a throwaway key goes through the same path as one signed
with the Gaskony keystore.

### Pictures

`node tests/screenshots.js` recaptures the four gateway-page pictures in `docs/images` (dashboard, IDE, script library, Diagnostics) from a
throwaway gateway running the built module (`./gradlew assemble` first; same environment variables as `run.js`). `node tests/designer-screenshots.js` recaptures the five `designer-*.png` pictures from the real Designer, set up as the Designer suite
sets it up (same requirements).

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

186 actions, one row each, all with a live test named. Ten rows also name unit tests:
the file watcher, the four on scripts folder links and swaps, the three on unreadable folders, failed saves and moves,
the legacy `index.json` migration and the completion cache. A covered row names the test file.

| Action | Surface | Test | Suite |
| --- | --- | --- | --- |
| POST /auth/session (issue session token) | Gateway REST | `tests/suites/rest.test.js` (issues a token); `tests/suites/permissions.test.js` (refuses a user without a role, 403); `tests/suites/web-scripts.test.js` (a page opened after the run limit is reached still gets its token and renames a script) | Live, Live2027 |
| Run limit: the 101st run in a user's minute is 429 with Retry-After; another user at the same address still runs | Gateway REST | `tests/suites/run-limit.test.js` (two users from one address); `RunLimitTest.java` (Retry-After value, per-address fallback) | Live, Live2027 |
| Web page: one session-token request when the page opens, shared by every view that needs a token | Web page | `tests/suites/run-limit.test.js` (counts POST /auth/session while the page opens); `web-ui/src/utils/api.test.ts` | Live, Live2027 |
| POST /api/v1/exec | Gateway REST | `tests/suites/rest.test.js` (exact result text: an int is `42`, not `42.0`; a dict reads as JSON); `gateway/src/test/java/com/gaskony/python3/gateway/BridgeNumberTypesTest.java` (a real bridge: ints come back as Integer / Long / BigInteger, floats as Double) | Live, Live2027 |
| POST /api/v1/eval | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/call-module | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/call-script | Gateway REST | `tests/suites/rest.test.js`; `tests/suites/permissions.test.js` (role) | Live, Live2027 |
| POST /api/v1/check-syntax | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/completions | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/example | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/version | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/pool-stats | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/pool-size | Gateway REST | `tests/suites/rest.test.js` (resize, out of range); `tests/suites/permissions.test.js` (role) | Live, Live2027 |
| GET /api/v1/health | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/status | Gateway REST | `tests/suites/rest.test.js`; `tests/suites-offline/offline-status.test.js` (failed state with reason and fix) | Live, Live2027 |
| GET /api/v1/versions | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/diagnostics | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/metrics | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/gateway-impact | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/metrics/script-metrics | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/monitoring/metrics | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/logs | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/scripts/save | Gateway REST | `tests/suites/rest.test.js`; `tests/suites/permissions.test.js` (role) | Live, Live2027 |
| GET /api/v1/scripts/load/{name} | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/scripts/list | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/scripts/delete/{name} | Gateway REST | `tests/suites/rest.test.js`; `tests/suites/permissions.test.js` | Live, Live2027 |
| GET /api/v1/scripts/available | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/packages/catalog | Gateway REST | `tests/suites/rest.test.js`; `tests/package-catalog.test.js` (its wheel list against the bundled files) | Live, Live2027, Rig |
| GET /api/v1/packages/status | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/packages/install/:name | Gateway REST | `tests/suites/rest.test.js` (bundled wheels); `tests/suites-download/download-packages.test.js` (data science with `pip check`; `web` into a 3.12 default and a second 3.11); `PackageBundleInstallTest` | Live, Live2027, Unit |
| POST /api/v1/packages/uninstall/:name | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/packages/verify | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| GET /api/v1/packages/search-pypi | Gateway REST | `tests/suites/rest.test.js` (real pypi.org, needs network) | Live, Live2027 |
| GET /api/v1/packages/pypi-info/{name} | Gateway REST | `tests/suites/rest.test.js` (needs network) | Live, Live2027 |
| GET /api/v1/distributions | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| POST /api/v1/distributions/install | Gateway REST | `tests/suites/rest.test.js` (3.12 over the network); `tests/suites-download/restart.test.js` | Live, Live2027 |
| POST /api/v1/distributions/uninstall | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| Removed routes (prometheus, circuit-breaker, alerts, historical) answer 404; admin key and X-Python3-Admin-Key open nothing; standalone.html is gone | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| Every route refuses a caller with no credentials | Gateway REST | `tests/suites/rest.test.js` | Live, Live2027 |
| system.python3.exec() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): Exec, ExecVars, ExecError) | Live, Live2027 |
| system.python3.eval() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): Eval, EvalVars) | Live, Live2027 |
| system.python3.callModule() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): CallModule) | Live, Live2027 |
| system.python3.callScript() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): CallScript, CallScriptKw, CallScriptVersion, CallScriptBadVersion, CallScriptMissing; also from a gateway timer and a tag-change script) | Live, Live2027 |
| system.python3.getVersion() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetVersion) | Live, Live2027 |
| system.python3.getPoolStats() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetPoolStats) | Live, Live2027 |
| system.python3.isAvailable() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): IsAvailable) | Live, Live2027 |
| system.python3.example() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): Example) | Live, Live2027 |
| system.python3.getDistributionInfo() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetDistributionInfo) | Live, Live2027 |
| system.python3.getAvailableScripts() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetAvailableScripts) | Live, Live2027 |
| system.python3.getExecutionStats() | Script function | `tests/suites/project-scripts.test.js` (Perspective button(s): GetExecutionStats) | Live, Live2027 |
| system.python3.resizePool() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live, Live2027 |
| system.python3.checkSyntax() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live, Live2027 |
| system.python3.getCompletions() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live, Live2027 |
| system.python3.getAvailableVersions() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live, Live2027 |
| system.python3.getDefaultVersion() (public method, not in the .properties docs) | Script function | `tests/suites/project-scripts.test.js` | Live, Live2027 |
| system.python3.callScript() writes an audit event | Script function | `tests/suites/project-scripts.test.js` | Live, Live2027 |
| system.python3.* from the Designer's own Script Console (Python3ClientFunctions, DesignerHook.initializeScriptManager, Python3Rpc.scriptingCall) | Designer | `tests/designer.js` "Ignition Script Console" (exec, eval, callModule, callScript; ints print as `42`, a float as `42.0`) | Designer, Designer2027 |
| system.python3.* from Vision client scripts (ClientHook, Python3Rpc.scriptingCall from a client session) | Vision client | `tests/vision.js` "Vision client startup script" (exec, eval, callModule, callScript, with their errors, in a real Vision client); "the gateway audit log records the Vision client's calls"; "a Vision client that has not signed in cannot call system.python3.callScript; a signed-in Vision user can" (the client's own RPC, `tests/vision-rpc/VisionRpc.java`) | Vision, Vision2027 |
| Python3Rpc.listScripts | RPC | `tests/designer.js` "Project Browser: Python 3 Scripts lists" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.loadScript | RPC | `tests/designer.js` "Script Console: Load" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.saveScript | RPC | `tests/designer.js` "Project Browser: script node" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.deleteScript | RPC | `tests/designer.js` "Project Browser: script node" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.exec | RPC | `tests/designer.js` "Script Console: Run" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getVersion | RPC | `tests/designer.js` "Tools menu" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getPoolStats | RPC | `tests/designer.js` "Tools menu" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.health | RPC | `tests/designer.js` "Tools menu" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getDiagnostics | RPC | `tests/designer.js` "Diagnostics dialog" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getModuleLogs | RPC | `tests/designer.js` "Diagnostics dialog" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getGatewayImpact | RPC | `tests/designer.js` "Diagnostics dialog" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getVersions | RPC | `tests/designer.js` "Script Console: the Python version selector" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getDistributions | RPC | `tests/designer.js` "Diagnostics dialog" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getPackageCatalog | RPC | `tests/designer.js` "Diagnostics dialog" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.checkSyntax | RPC | `tests/designer.js` "Script Console: the syntax check" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.getCompletions | RPC | `tests/designer.js` "Script Console: Autocomplete" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.createScript | RPC | `tests/designer.js` "Script Console: Save As" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.saveLoadedScript | RPC | `tests/designer.js` "Script Console: Save" (from the real Designer's session) | Designer, Designer2027 |
| Python3Rpc.scriptingCall | RPC | `tests/designer.js` "Ignition Script Console" (from the real Designer's session) | Designer, Designer2027 |
| Dashboard: Python status card (found / not found, where, why, fix) | Web page | `tests/suites/web-ui.test.js`; `tests/suites-offline/offline-status.test.js` | Live, Live2027 |
| Sidebar: open Dashboard | Web page | `tests/suites/web-ui.test.js` (the page opens on it) | Live, Live2027 |
| Sidebar: open IDE | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Sidebar: open Scripts | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Sidebar: open Python Versions | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Sidebar: open Packages | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Sidebar: open Diagnostics | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Sidebar: open Logs | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Sidebar: unsaved-changes marker on IDE | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: edit code | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: Run (button and Ctrl+Enter) | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: Save | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: Save As (dialog with name, folder, description; a name already there is refused) | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: Ctrl+S | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: Clear (asks first) | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: open saved script menu / load script | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: unsaved marker in the editor bar | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: code kept when switching views | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| IDE: autocomplete (Ctrl+Space) | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Scripts tree: delete script | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Python Versions: Install a version | Web page | `tests/suites/web-ui.test.js` (needs network) | Live, Live2027 |
| Python Versions: Uninstall a version | Web page | `tests/suites/web-ui.test.js` (needs network) | Live, Live2027 |
| Packages: Install a catalog package | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Packages: Uninstall a package | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Packages: PyPI search box | Web page | `tests/suites/web-ui.test.js` (needs network) | Live, Live2027 |
| Role banner: signed in but refused a token | Web page | `tests/suites-offline/offline-status.test.js` | Live, Live2027 |
| Diagnostics: open (live module log) | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Logs view: open | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Sidebar: collapse / expand | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Dashboard: Refresh | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Dashboard: Open IDE | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Dashboard: Manage Packages | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| IDE: choose Python version | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| IDE: toggle split layout | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| IDE: Output / Errors tabs | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| IDE: clear output | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Scripts: Refresh | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Scripts: Import .py (modal): import, taken name refused, Replace | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Scripts: New Folder | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Scripts: New Script (a new name creates the file; an existing name is refused and the script is untouched) | Web page | `tests/suites/web-ui.test.js` | Live, Live2027 |
| Scripts tree: select script | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Scripts tree: filter | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Scripts tree: refresh | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Scripts tree: expand / collapse folder | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Scripts tree: rename script | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Scripts tree: move script to folder | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Script detail: Copy | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Script detail: Export | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Script detail: Edit | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Script detail: Cancel edit | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Script detail: Save | Web page | `tests/suites/web-scripts.test.js` | Live, Live2027 |
| Python Versions: Refresh | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Packages: Verify all | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Packages: Install package (modal: name, version constraint, Use latest, Install, Cancel) | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Packages: Refresh | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Packages: Installed / Search tabs (Search tab is used by the PyPI test) | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Packages: filter installed list | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Packages: PyPI result expand, pick version | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Packages: PyPI Install | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Diagnostics: Refresh | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Diagnostics: Raw Diagnostics popup (opens from the header; closes on its X and on Escape) | Web page | `tests/suites/web-pages.test.js`; `web-ui/src/components/DiagnosticsView.test.tsx` | Live, Live2027 |
| Dashboard: the page fits 1366x640 (the four cards on one row, the Python banner and both Quick Actions inside the viewport; neither the page nor the Dashboard scrolls) | Web page | `tests/suites/web-ui.test.js` "layout at 1366x640: Dashboard shows its four cards on one row" and "layout at 1366x640: Dashboard has no page scroll" | Live, Live2027 |
| Every Web UI page fits 1366x640 (Dashboard, IDE, Scripts, Python Versions, Packages, Diagnostics, Logs: no page scroll, no stray scroll bar, nothing beyond the window or the frame, nothing clipped by a panel that hides its overflow; the pages checked are exactly the sidebar's) | Web page | `tests/suites/web-ui.test.js` "layout at 1366x640: &lt;page&gt; has no page scroll" (one per page) and "the fit checks cover every view in the sidebar" | Live, Live2027 |
| Audit log: a multi-line script's record keeps its line break visible as `\n`, one line (GET /logs, Logs view, Diagnostics page log) | Gateway REST + Web page | `tests/suites/web-pages.test.js` "Audit log"; `Python3RestEndpointsUtilTest` (the escape) | Live, Live2027 |
| Diagnostics: the page fits 1366x640 (all six metric cards, Max Latency and Error Rate included, inside the viewport; neither the page nor the Diagnostics body scrolls) | Web page | `tests/suites/web-ui.test.js` "layout at 1366x640: Diagnostics shows every metric card" and "layout at 1366x640: Diagnostics has no page scroll" | Live, Live2027 |
| Diagnostics: log level filter | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Diagnostics: pause log | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Diagnostics: auto-scroll log | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Diagnostics: edit pool size | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Logs view: level, filter, pause, auto-scroll, refresh, load more | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Toast: close | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Error boundary: reset | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Login prompt when the gateway rejects the session | Web page | `tests/suites/web-pages.test.js` | Live, Live2027 |
| Tools menu: open Python 3 Script Console | Designer | `tests/designer.js` "Tools menu" | Designer, Designer2027 |
| Script Console: Run (button, Ctrl+Enter) | Designer | `tests/designer.js` "Script Console: Run" (an int prints as `42`, not `42.0`); `gateway/src/test/java/com/gaskony/python3/gateway/BridgeNumberTypesTest.java` (a dict prints as JSON) | Designer, Designer2027 |
| Script Console: Python version selector | Designer | `tests/designer.js` "Script Console: the Python version selector" | Designer, Designer2027 |
| Script Console: Load (Ctrl+O) | Designer | `tests/designer.js` "Script Console: Load" | Designer, Designer2027 |
| Script Console: Save (Ctrl+S) | Designer | `tests/designer.js` "Script Console: Save (Ctrl+S)" and "Script Console: Save over a script someone else changed" | Designer, Designer2027 |
| Script Console: Save As | Designer | `tests/designer.js` "Script Console: Save As" | Designer, Designer2027 |
| Script Console: Clear (Ctrl+L) | Designer | `tests/designer.js` "Script Console: Clear" | Designer, Designer2027 |
| Script Console: Diagnostics | Designer | `tests/designer.js` "Diagnostics dialog" | Designer, Designer2027 |
| Script Console: Split | Designer | `tests/designer.js` "Script Console: Split" | Designer, Designer2027 |
| Script Console: Help | Designer | `tests/designer.js` "Script Console: Help" | Designer, Designer2027 |
| Script Console: Theme toggle | Designer | `tests/designer.js` "Script Console: Theme" | Designer, Designer2027 |
| Script Console: Find / Replace (Ctrl+F) | Designer | `tests/designer.js` "Script Console: Find / Replace" | Designer, Designer2027 |
| Script Console: Autocomplete (Ctrl+Space) | Designer | `tests/designer.js` "Script Console: Autocomplete" (an entry starts with the whole name); `designer/src/test/java/com/gaskony/python3/designer/CompletionPopupTest.java` (list text through the library's renderer, the inserted name, list width, description pane HTML) | Designer, Designer2027 |
| Script Console: Syntax check while typing | Designer | `tests/designer.js` "Script Console: the syntax check" | Designer, Designer2027 |
| Diagnostics dialog: Diagnostics and Environment tabs, log filters, refresh | Designer | `tests/designer.js` "Diagnostics dialog" | Designer, Designer2027 |
| Diagnostics dialog: the log's Time and Level columns show their header and every value whole; a two-line script's audit row shows its line break as `\n` | Designer | `tests/designer.js` "Diagnostics dialog" (the probe's per-column needed width; the row's drawn text after a Console syntax check); `DiagnosticsLogColumnsTest` | Designer, Designer2027 |
| Project Browser: Python 3 Scripts node (New Script, New Folder, Refresh, Open Script Console, load tree) | Designer | `tests/designer.js` "Project Browser: Python 3 Scripts lists", "Project Browser: New Script and New Folder", "Project Browser: Open Script Console" | Designer, Designer2027 |
| Project Browser: folder node (New Script, New Folder, Rename, Delete) | Designer | `tests/designer.js` "Project Browser: folder node" | Designer, Designer2027 |
| Project Browser: script node (Open, Rename, Delete, Export, Copy Name) | Designer | `tests/designer.js` "Project Browser: script node" | Designer, Designer2027 |
| Process pool health check (every 30 s, replaces dead executors) | Background job | `tests/suites/rest.test.js` (an execution killed by the CPU limit is replaced and the pool serves again) | Live, Live2027 |
| Per-execution CPU limit | Background job | `tests/suites/rest.test.js` | Live, Live2027 |
| Script repository file watcher (hot-reload of dropped .py files) | Background job | `tests/suites/project-scripts.test.js` (scripts dropped into the folder are called); `ScriptWatcherMoveTest`, `ScriptWatcherChurnTest`, `ScriptWatcherPassTest`, `ScriptScanUnreadableTest` | Live, Live2027, Unit |
| Scripts folder that is a symbolic link (listed at start, scripts added later seen, saves land in the target, followed when the folder is made again or replaced by a link while running) | Background job | `tests/suites/scripts-folder.test.js` "scripts folder link"; `tests/suites-download/scripts-restart.test.js` "a scripts folder that is a link"; `gateway/src/test/java/com/gaskony/python3/gateway/ScriptsFolderLinkTest.java` | Live, Live2027, Unit |
| Scripts link whose target changes (target removed and made again is listed, watched and saved into; a save just after a re-point lands in the new target; a dangling or looping link at start or while running keeps the repository, refuses a save clearly, and is picked up once it leads to a folder) and a save into a folder of the tree that is a link (refused, nothing written) | Background job, Script save | `tests/suites/scripts-folder.test.js` "scripts link re-pointed", "dangling or looping scripts link", "a save into a folder of the tree that is a link"; `tests/suites-download/scripts-restart.test.js` "a dangling scripts link" (looping at start: unit only); `gateway/src/test/java/com/gaskony/python3/gateway/ScriptsFolderLinkTargetTest.java` | Live, Live2027, Unit |
| Scripts link chains no watch reports (the target's parent removed and made again; a link in the middle of the target's path re-pointed), a folder link pointing inside the tree (refused, message says only that it is a link), a scripts link to a file (one warning, a save refused clearly, picked up once it is a folder) | Background job, Script save | `tests/suites/scripts-folder.test.js` "scripts link chains", "a save into a folder of the tree that is a link" (the one warning in the log: unit only); `gateway/src/test/java/com/gaskony/python3/gateway/ScriptsFolderLinkChainTest.java` | Live, Live2027, Unit |
| Scripts folder changes that keep its real path or only the tick sees (a linked target swapped in by two renames; an empty target removed and made again; the tick under steady events beside the scripts folder; a plain scripts folder replaced by a file, a save refused clearly; a tick's pass seen by the pass hook; a missing plain scripts folder made by a save; the "replaced by another folder" log line only for another folder) | Background job, Script save | `tests/suites/scripts-folder.test.js` "scripts folder swapped or replaced" (unit only: steady events, the pass hook, the log line); `gateway/src/test/java/com/gaskony/python3/gateway/ScriptsFolderSwapTest.java` | Live, Live2027, Unit |
| A scripts folder or a folder in it that the gateway cannot read (a subfolder is left out and the rest listed and saved, its scripts back once readable; with the scripts folder unlistable, a save, new or existing, is written and says it cannot be listed, and the scripts already listed stay) | Script save, Background job | `tests/suites/scripts-faults.test.js` "cannot read" and "cannot list"; `gateway/src/test/java/com/gaskony/python3/gateway/ScriptScanUnreadableTest.java` | Live, Live2027, Unit |
| A save that fails part-way (a new script's `.py` removed again; an existing one's put back, and a file that could not be read or opened said to be never written; when the undo fails too, the message names each file not put back and whether it is left as written, as it was before or in an unknown state; a case-only rename gives the old spellings back, and says which name could not be renamed back or which folders stay merged) | Script save | `tests/suites/scripts-faults.test.js` "second file cannot be written", "cannot be opened" and "undo fails too"; `gateway/src/test/java/com/gaskony/python3/gateway/ScriptsFolderSaveRaceTest.java` (unit only: an unreadable sidecar, the as-it-was and unknown states, the case-only rename, and with no file key, as on Windows; a linked file in a swapped folder, a link to a missing file refused, a read-only folder; in `PinnedFolderTest`: a write that fails part-way, plain and linked; in `CaseRenameUndoTest`: Windows paths) | Live, Live2027, Unit |
| A move whose old copy cannot be cleared away (old sidecar not removable: the new copy is kept and the message says what to remove; old folder not removable: the move stands) | Script save | `tests/suites/scripts-faults.test.js` "old sidecar" and "old folder"; `gateway/src/test/java/com/gaskony/python3/gateway/ScriptsFolderSaveRaceTest.java` | Live, Live2027, Unit |
| The legacy `index.json` migration refuses a linked folder, keeps it aside and does not migrate again, and writes nothing when its archive move fails, refuses an empty entry, one whose sidecar or .py write fails (part-way included), one of the wrong JSON type and a second with the same name, with nothing left behind and no empty refused list, and finishes a .py a cut-short start left without ever truncating it; on the recovery re-run, and against a .py already there, refuses an entry differing only by case; puts entries in folders differing only by case into one folder; the same case checks on a case-insensitive file system (Jimfs, Windows rules); a folder chosen over a file, or a real folder over a link, differing only by case and listed before it, and the exact spelling first | Background job | `tests/suites-download/scripts-restart.test.js` "a legacy index.json is migrated" and `tests/suites/zz-casefold-migration.test.js` (live: the migration, the linked folder, the clashing and cut-short entries, the case-insensitive folder; unit only: every case that injects a failure or a change at a step of the migration, the failed archive move, the recovery re-run); `gateway/src/test/java/com/gaskony/python3/gateway/LegacyIndexMigrationLinkTest.java`, `gateway/src/test/java/com/gaskony/python3/gateway/MigrationCaseInsensitiveTest.java` | Live, Live2027, Unit |
| Deferred startup: pool spawn and Jedi auto-install | Background job | `tests/suites/rest.test.js` (completions on a fresh gateway) | Live, Live2027 |
| Completion cache (a folder per Python process slot in the module's data folder, kept by the process that replaces one, removed when the module starts and stops; cache files written whole or not at all; a damaged one removed and rebuilt) | Background job | `tests/suites/completions-cache.test.js`; `gateway/src/test/java/com/gaskony/python3/gateway/ParserCacheTest.java` | Live, Live2027, Unit |
| Audit log writer (one JSON object per line) | Background job | `tests/suites/project-scripts.test.js` | Live, Live2027 |
| Installed Python's pool starts on install, stops on uninstall; default unchanged after restart | Background job | `tests/suites/rest.test.js`; `tests/suites-download/restart.test.js` | Live, Live2027 |
| CSRF token expiry (refused after `ignition.python3.csrf.expiry.seconds`, removed by the cleanup) | Background job | `tests/suites-download/csrf-expiry.test.js` | Live, Live2027 |
| Executor timeout watchdog (a run past `ignition.python3.exec.timeout.seconds` is stopped and the pool recovers) | Background job | `tests/suites/exec-timeout.test.js` | Live, Live2027 |

## Properties proved by unit tests

These are not actions, so they are not in the inventory: each is a collision a live run cannot time. Each test forces it
every time, with a hook at the exact step. All are under `gateway/src/test/java/com/gaskony/python3/gateway/`.

| Property | Tests |
| --- | --- |
| Two saves at once give one winner and one refusal: two creates of one script, two editors saving over the same version, two names differing only by case. A save into the folder a delete is emptying waits for the delete | `ScriptSaveCollisionTest.java` |
| A save while the scripts link's target is renamed away, or swapped by two renames, at each step of its writes, is refused: no stray target made, nothing split or half-written left, the folder swapped in not touched, a move's old copy removed only in the tree written, and a late refusal says the move was done. Without a directory handle (macOS) or a file key (Windows) the folder swapped in is neither written into nor undone, and the message says where files were left | `ScriptsFolderSaveRaceTest.java`; `ScriptsFolderSwapTest.java` (`aSaveDuringATwoRenameSwapMakesNoStrayTarget`) |
| Something else removes the save's folder between two of its writes: the write-back finds nothing, which is not an undo, and the caller is told which file | `ScriptsFolderSaveRaceTest.java` (`aWriteBackThatFindsNothingIsNotCountedAsUndone`) |
| Something else renames the save's folder between two of its writes, without a directory handle: the message names that folder, not the scripts folder | `ScriptsFolderSaveRaceTest.java` (`withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged`) |
| Something else removes a move's old folder before the old copy is removed: the save says the script is no longer there and puts the new copy back | `ScriptsFolderSaveRaceTest.java` (`aMoveWhoseOldFolderWasRemovedSaysSo`) |
| Something else makes a file in a move's old folder as it is being removed: the move stands and the folder is left with the file | `ScriptsFolderSaveRaceTest.java` (`aMoveWhoseOldFolderCannotBeRemovedStands`) |

## The Designer suite

`node tests/designer.js` (after `./gradlew assemble`; `PY3_MODL` as for the release run) starts a throwaway 8.3.10 gateway
(2027 with `IGNITION_IMAGE`, as in the Designer2027 row)
with `tests/rig.js` (the Py3Fixture project and scripts, and Python 3.12 installed beside the 3.11 the module downloads, so the
version selector has a choice), then the real Designer:

- **The Designer** runs in a container built from `tests/designer-image` (the gateway image's own launch client and Linux Java
  runtime, plus X libraries and GTK). `launch.sh` lets the launch client download the Designer from the gateway, as the
  native Designer Launcher does, then starts it with `tests/designer-probe/Probe.java` as a Java agent. The probe only reads:
  where each window, button, text, table row and tree row is, and what it says. It comes from the Camera Driver module's
  Designer suite, with read-outs added for colour, text selection, split orientation and the editor's syntax notices.
- **Input** is xdotool on an Xvfb display (1920x1080) with openbox as the window manager, so every click and key goes
  through X as a person's would. Code goes into the Console by paste (xclip), as a person pastes code in.
- **Sign-in** is the gateway's `admin` user on the Designer's login window, then the project is opened from Open/Create Project.
- **Checks** read where the result lands: the `.py` and `.meta.json` files in the gateway container, the Console's output and
  status bar, the dialog the Designer shows, a file the Designer wrote (Export), the X clipboard (Copy Name).

Each test is named in the inventory. 21 tests. Each is break-checked: with the behaviour
it checks broken on purpose in the module, the test fails (the commit that added the suite lists the breaks).

The Designer suite does not cover:

- **A Designer user without an author role** (saving and deleting refused with the roles named). Only `RpcRoleGateTest.java`
  covers the RPC role gate, with the session's `ClientReqSession.User` supplied; the suite signs in as `admin` only.
- **The `system.python3.` tooltips** in the Designer's own Script Console.
- **Refusals when the gateway is stopped mid-session.**

## The Vision client suite

`node tests/vision.js` (after `./gradlew assemble`; `PY3_MODL` as for the release run) starts a throwaway 8.3.10 gateway
(2027 with `IGNITION_IMAGE`, as in the Vision2027 row) with
`tests/rig.js` and the Py3Fixture project, then a real Vision client of that project:

- **The client** runs in the Designer suite's container (`tests/designer-image`). `launch.sh` with `SCOPE=C` starts it the way
  the gateway's own `lib/core/launch/legacyClient.sh` does: the gateway image's launch client, scope `C`, main
  `ClientLaunchHook`, `-Dignition.project=Py3Fixture`, `-Dignition.runtimeOverride=true`. The launch client downloads the
  client and every module's client jars (this module's `client.jar` among them) from the gateway; the client runs in that JVM,
  with the same probe agent as the Designer.
- **Sign-in** is xdotool into the client's own login window (user `admin`). A Vision client signs in against the project's user
  source, so the fixture carries a `global-props` naming the internal source `default` (`tests/fixtures/vision-global-props.data.bin`,
  written by Ignition's own `GlobalProps`: `tests/fixtures/tools/GlobalPropsGen.java`).
- **The calls**: the project's Vision client startup script (`com.inductiveautomation.vision/startup/onStartup.py`) calls the
  eleven `system.python3` calls a Vision client has (exec, eval, callModule, callScript, and their refusals) and writes each
  result to `/tmp/py3-proof` on the client's own disk. The suite reads those files out of the client container and asserts the
  real values exactly as the script wrote them (`42`, `10`, `2` as ints, `math.sqrt`'s `42.0` as a float, and the error texts), then the gateway's audit lines for the client-only calls (user `admin`).
- **Not signed in**: `tests/vision-rpc/VisionRpc.java`, compiled against the gateway's own `lib/core/common` jars, sends the
  client's RPC call (`POST /data/rpc/com.gaskony.python3/python3/scriptingCall`, scope `C`, Ignition's `ProtoRpcSerializer`,
  gzip'd), as captured from the real client. The pre-login handshake issues no session; with no session header the call is
  refused (403 "Missing session ID"), with a made-up one too ("Invalid session"); after a classic Vision sign-in `callScript`
  returns 42; after sign-out the same session id is refused ("Invalid session").

3 tests. Break-checks: with `Python3ClientFunctions.fromJson` reading numbers with `getAsDouble()` again, the first fails
(expected `'42'`, got `'42.0'`); the Designer's "Ignition Script Console" test fails the same way (`42.0 42.0 42.0 42.0`). With the `system.python3` registration removed from
`ClientHook.initializeScriptManager`, the first two fail ("object has no attribute 'python3'"); with `@RpcDelegate.RunsOnClient`
removed from `scriptingCall`, all three fail ("client is missing required permission"). With the no-user check in
`requireScriptingRole` disabled, the third test still passes: Ignition 8.3.10 refuses a client with no signed-in user before the
module is reached, so only `RpcRoleGateTest.aVisionSessionWithNoSignedInUserIsRefusedEverything` fails on that break. Without
`@RpcDelegate.RunsOnClient` on `scriptingCall` the 8.3 RPC router refuses every Vision call ("client is missing required permission");
`RpcRoleGateTest.onlyScriptingCallIsOpenToVisionClientsAtTheRouter` holds that no other RPC method is open to a client.

The Vision suite does not cover a Vision button or window script (only the client startup script), a Vision user without an
author role (refused exec, allowed callScript; `RpcRoleGateTest.java` only), or the `system.python3` functions the client does
not have (the diagnostics functions are gateway and Designer only).
