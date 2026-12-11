# Testing

This repo has unit suites only. Nothing here starts a gateway, a browser or a Designer, so by the
rule that an action counts as covered only when a test does it on the real surface and checks the
real result, **every action below is uncovered**. The `(unit: ...)` note names the mocked unit
test that exercises the code behind it; that is extra assurance, not coverage.

## Unit suites

- **Gateway** (`gateway/src/test/java`, JUnit 5, Mockito, AssertJ): 636 tests in 40 classes. The
  handler tests call the handler methods with a mocked request and response and a mocked script
  module; the pool and executor tests start real `python3` subprocesses, so `python3` must be on
  the PATH.
- **Designer** (`designer/src/test/java`): 10 tests in 3 classes (metrics, theme, manager smoke).
  No Swing UI is driven.
- **Web UI** (`web-ui/src/**/*.test.tsx`, Vitest, Testing Library): 43 tests; renders each view against a
  mocked `fetch` (`web-ui/src/test/gatewayMock.ts`). No gateway behind it.
- **Common**: no tests.

Coverage numbers are in [CODE_COVERAGE.md](CODE_COVERAGE.md). `docs/development/E2E_TESTS.md` is a
manual procedure, not an automated suite.

## Suites

| Suite | Command |
| --- | --- |
| Gateway and Designer unit tests | `./gradlew --no-daemon test --rerun-tasks` |
| Web UI unit tests | `cd web-ui && npm test` |

## Action inventory

179 actions, one row each, enumerated from `Python3RestEndpoints.java` routes, `Python3ScriptModule`
public methods, `Python3Rpc`, `web-ui/src` controls, the Designer's Swing actions and the
gateway's background threads. A covered row's Test cell starts with the test file in backticks and
its Suite cell names a suite above.

| Action | Surface | Test | Suite |
| --- | --- | --- | --- |
| POST /auth/session (issue session token) | Gateway REST | uncovered (unit: AuthSessionRoleBindingTest.java) | |
| POST /api/v1/exec | Gateway REST | uncovered (unit: ExecutionHandlersTest.java) | |
| POST /api/v1/shell-interactive/create | Gateway REST | uncovered | |
| POST /api/v1/shell-interactive/exec | Gateway REST | uncovered | |
| POST /api/v1/shell-interactive/close | Gateway REST | uncovered | |
| POST /api/v1/eval | Gateway REST | uncovered (unit: ExecutionHandlersTest.java) | |
| POST /api/v1/call-module | Gateway REST | uncovered (unit: ExecutionHandlersTest.java) | |
| POST /api/v1/call-script | Gateway REST | uncovered (unit: ExecutionHandlersTest.java) | |
| POST /api/v1/check-syntax | Gateway REST | uncovered (unit: ExecutionHandlersTest.java) | |
| POST /api/v1/completions | Gateway REST | uncovered (unit: ExecutionHandlersTest.java) | |
| GET /api/v1/example | Gateway REST | uncovered (unit: ExecutionHandlersTest.java) | |
| GET /api/v1/version | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/pool-stats | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| POST /api/v1/pool-size | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/health | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/versions | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/diagnostics | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/metrics | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/gateway-impact | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/metrics/script-metrics | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/metrics/historical | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/metrics/alerts | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/monitoring/metrics | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/monitoring/circuit-breaker | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/monitoring/alerts | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| GET /api/v1/monitoring/prometheus | Gateway REST | uncovered (unit: PrometheusExporterTest.java, exporter only, not the route) | |
| GET /api/v1/logs | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| POST /api/v1/scripts/save | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| GET /api/v1/scripts/load/{name} | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| GET /api/v1/scripts/list | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| POST /api/v1/scripts/delete/{name} | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| GET /api/v1/scripts/available | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| GET /api/v1/packages/catalog | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| GET /api/v1/packages/status | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| POST /api/v1/packages/install/:name | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| POST /api/v1/packages/uninstall/:name | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| POST /api/v1/packages/verify | Gateway REST | uncovered (unit: ScriptAndPackageHandlersTest.java) | |
| GET /api/v1/packages/search-pypi | Gateway REST | uncovered | |
| GET /api/v1/packages/pypi-info/{name} | Gateway REST | uncovered | |
| GET /api/v1/distributions | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| POST /api/v1/distributions/install | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| POST /api/v1/distributions/uninstall | Gateway REST | uncovered (unit: MonitoringHandlersTest.java) | |
| system.python3.exec() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.eval() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.callModule() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.getVersion() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.getPoolStats() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.isAvailable() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.example() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.getDistributionInfo() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.getAvailableScripts() | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.callScript() | Script function | uncovered (unit: Python3ScriptRepositoryFileBackedTest.java) | |
| system.python3.resizePool() (public method, not in the .properties docs) | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.checkSyntax() (public method, not in the .properties docs) | Script function | uncovered (unit: Python3ScriptModuleTest.java) | |
| system.python3.getCompletions() (public method, not in the .properties docs) | Script function | uncovered | |
| system.python3.getExecutionStats() (public method, not in the .properties docs) | Script function | uncovered | |
| system.python3.getAvailableVersions() (public method, not in the .properties docs) | Script function | uncovered | |
| system.python3.getDefaultVersion() (public method, not in the .properties docs) | Script function | uncovered | |
| Python3Rpc.listScripts | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.loadScript | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.saveScript | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.deleteScript | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.exec | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.eval | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getVersion | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getPoolStats | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.health | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getDiagnostics | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getModuleLogs | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getGatewayImpact | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getVersions | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getDistributions | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getPackageCatalog | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.checkSyntax | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Python3Rpc.getCompletions | RPC | uncovered (unit: Python3RpcHandlerTest.java) | |
| Sidebar: open Dashboard | Web page | uncovered (unit: web-ui/src/App.test.tsx) | |
| Sidebar: open IDE | Web page | uncovered | |
| Sidebar: open Scripts | Web page | uncovered | |
| Sidebar: open Python Versions | Web page | uncovered | |
| Sidebar: open Packages | Web page | uncovered | |
| Sidebar: open Diagnostics | Web page | uncovered | |
| Sidebar: open standalone IDE in a new tab | Web page | uncovered | |
| Sidebar: collapse / expand | Web page | uncovered | |
| Dashboard: Refresh | Web page | uncovered (unit: web-ui/src/components/DashboardView.test.tsx) | |
| Dashboard: Open IDE | Web page | uncovered | |
| Dashboard: Open Terminal (navigates to a view id App.tsx does not handle, so it shows the dashboard) | Web page | uncovered | |
| Dashboard: Manage Packages | Web page | uncovered | |
| Dashboard: open standalone IDE | Web page | uncovered | |
| IDE: choose Python version | Web page | uncovered | |
| IDE: open saved script menu / load script | Web page | uncovered (unit: web-ui/src/components/IDEView.test.tsx) | |
| IDE: edit code | Web page | uncovered | |
| IDE: Run (execute code) | Web page | uncovered (unit: web-ui/src/components/IDEView.test.tsx) | |
| IDE: toggle split layout | Web page | uncovered | |
| IDE: Save | Web page | uncovered | |
| IDE: Save As | Web page | uncovered | |
| IDE: Clear | Web page | uncovered | |
| IDE: Output / Errors tabs | Web page | uncovered | |
| IDE: clear output | Web page | uncovered | |
| Scripts: Refresh | Web page | uncovered | |
| Scripts: Import .py (modal: choose file, name, description, Import, Close) | Web page | uncovered | |
| Scripts: New Folder | Web page | uncovered (unit: web-ui/src/components/ScriptsView.test.tsx) | |
| Scripts: New Script | Web page | uncovered (unit: web-ui/src/components/ScriptsView.test.tsx) | |
| Scripts tree: select script | Web page | uncovered | |
| Scripts tree: filter | Web page | uncovered | |
| Scripts tree: refresh | Web page | uncovered | |
| Scripts tree: expand / collapse folder | Web page | uncovered | |
| Scripts tree: rename script | Web page | uncovered | |
| Scripts tree: move script to folder | Web page | uncovered | |
| Scripts tree: delete script | Web page | uncovered (unit: web-ui/src/components/ScriptsView.test.tsx) | |
| Script detail: Copy | Web page | uncovered | |
| Script detail: Export | Web page | uncovered | |
| Script detail: Edit | Web page | uncovered | |
| Script detail: Cancel edit | Web page | uncovered | |
| Script detail: Save | Web page | uncovered | |
| Python Versions: Refresh | Web page | uncovered | |
| Python Versions: Install a version | Web page | uncovered (unit: web-ui/src/components/VersionsView.test.tsx) | |
| Python Versions: Uninstall a version | Web page | uncovered | |
| Packages: Verify all | Web page | uncovered | |
| Packages: Install package (open modal) | Web page | uncovered | |
| Packages: modal name, version constraint, Use latest, Install, Cancel / close | Web page | uncovered | |
| Packages: Refresh | Web page | uncovered | |
| Packages: Installed / Search tabs | Web page | uncovered | |
| Packages: filter installed list | Web page | uncovered (unit: web-ui/src/components/PackagesView.test.tsx) | |
| Packages: Install a catalog package | Web page | uncovered (unit: web-ui/src/components/PackagesView.test.tsx) | |
| Packages: Uninstall a package | Web page | uncovered | |
| Packages: PyPI search box | Web page | uncovered | |
| Packages: PyPI result expand, pick version | Web page | uncovered | |
| Packages: PyPI Install | Web page | uncovered | |
| Diagnostics: Refresh | Web page | uncovered | |
| Diagnostics: raw data expand / collapse | Web page | uncovered | |
| Diagnostics: log level filter | Web page | uncovered (unit: web-ui/src/components/DiagnosticsView.test.tsx) | |
| Diagnostics: pause log | Web page | uncovered | |
| Diagnostics: auto-scroll log | Web page | uncovered | |
| Diagnostics: edit pool size | Web page | uncovered (unit: web-ui/src/components/DiagnosticsView.test.tsx) | |
| Logs view (LogsView.tsx, not mounted by App.tsx, unreachable): level, filter, pause, auto-scroll, refresh, load more | Web page | uncovered | |
| Toast: close | Web page | uncovered | |
| Error boundary: reset | Web page | uncovered | |
| Login prompt when the gateway rejects the session | Web page | uncovered (unit: web-ui/src/App.test.tsx) | |
| Tools menu: open Python 3 Script Console | Designer | uncovered | |
| Script Console: Run (button, Ctrl+Enter) | Designer | uncovered | |
| Script Console: Python version selector | Designer | uncovered | |
| Script Console: Load (button, Ctrl+O) | Designer | uncovered | |
| Script Console: Save (button, Ctrl+S) | Designer | uncovered | |
| Script Console: Save As | Designer | uncovered | |
| Script Console: Clear (button, Ctrl+L) | Designer | uncovered | |
| Script Console: Diagnostics | Designer | uncovered | |
| Script Console: Split | Designer | uncovered | |
| Script Console: Help | Designer | uncovered | |
| Script Console: Theme toggle | Designer | uncovered | |
| Script Console: Find / Replace (Ctrl+F): Find Next, Find Previous, Replace, Replace All, Count, Match Case, Whole Word, Regex | Designer | uncovered | |
| Script Console: Autocomplete (Ctrl+Space) | Designer | uncovered | |
| Script Console: Syntax check while typing | Designer | uncovered | |
| Diagnostics dialog: Diagnostics tab | Designer | uncovered | |
| Diagnostics dialog: Environment tab | Designer | uncovered | |
| Diagnostics dialog: log filter ALL / ERROR / WARN / INFO | Designer | uncovered | |
| Diagnostics dialog: module-only log toggle | Designer | uncovered | |
| Diagnostics dialog: Refresh logs | Designer | uncovered | |
| Diagnostics dialog: Refresh environment | Designer | uncovered | |
| Project Browser, Python 3 Scripts node: New Script... | Designer | uncovered | |
| Project Browser, Python 3 Scripts node: New Folder... | Designer | uncovered | |
| Project Browser, Python 3 Scripts node: Refresh | Designer | uncovered | |
| Project Browser, Python 3 Scripts node: Open Script Console | Designer | uncovered | |
| Project Browser, Python 3 Scripts node: (first open) load tree from gateway | Designer | uncovered | |
| Project Browser, folder node: New Script... | Designer | uncovered | |
| Project Browser, folder node: New Folder... | Designer | uncovered | |
| Project Browser, folder node: Rename Folder... | Designer | uncovered | |
| Project Browser, folder node: Delete Folder | Designer | uncovered | |
| Project Browser, script node: Open in Script Console | Designer | uncovered | |
| Project Browser, script node: Rename... | Designer | uncovered | |
| Project Browser, script node: Delete | Designer | uncovered | |
| Project Browser, script node: Export as .py... | Designer | uncovered | |
| Project Browser, script node: Copy Name | Designer | uncovered | |
| Process pool health check (every 30 s, replaces dead executors) | Background job | uncovered (unit: Python3ProcessPoolTest.java) | |
| Script repository file watcher (hot-reload of .py edits, about 1 s) | Background job | uncovered (unit: Python3ScriptRepositoryFileBackedTest.java) | |
| Deferred startup: pool spawn and Jedi auto-install (Python3-DeferredInit, jedi thread) | Background job | uncovered (unit: GatewayHookAsyncStartupTest.java) | |
| Audit log writer thread and daily file rotation | Background job | uncovered (unit: Python3AuditEventTest.java, event construction only) | |
| CSRF token expiry cleanup (runs on token issue) | Background job | uncovered (unit: CsrfProtectionTest.java) | |
| Interactive shell idle-session cleanup (cleanupInactiveSessions has no caller, never runs) | Background job | uncovered | |
| Executor timeout watchdog thread (Python3Executor-Timeout) | Background job | uncovered (unit: Python3ExecutorTest.java) | |
