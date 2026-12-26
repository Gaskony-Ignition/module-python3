# Code Coverage Report

**Generated:** 25/12/2026, from a clean `./gradlew --no-daemon test --rerun-tasks` (which writes `jacocoTestReport`) at v5.0.1
**Tool:** JaCoCo 0.8.16 (`jacoco { toolVersion }` in `gateway/build.gradle.kts`)

These are unit-test numbers only. The live suites (a real gateway and browser) are described in
[TESTING.md](TESTING.md), with the action inventory; they are not part of this coverage figure.

## Current coverage (gateway scope)

| Metric | Missed | Covered | Percentage |
|--------|--------|---------|------------|
| Instructions | 9,666 | 16,184 | 62.6% |
| Branches | 1,203 | 1,210 | 50.1% |
| Lines | 2,191 | 3,667 | 62.6% |
| Methods | 172 | 523 | 75.3% |

The build fails below 50% instruction coverage (`jacocoTestCoverageVerification`).

**Tests run:** 689, all passing, none skipped: 655 gateway (57 test classes), 34 designer (9 classes), 0 common, 0 client
(26/12/2026), measured as root and as an ordinary user. `ScriptScanUnreadableTest` takes a folder's permission away for real
as an ordinary user, and as root (which reads every folder) makes the same path unreadable through a test seam.
The coverage table above was not regenerated for the 66 tests added in 5.0.1. `v5.0.0` runs 623 unit tests (598 gateway in
45 classes, 25 designer), measured; that version of this document said 620 / 44 classes, 3 tests and 1 class short.
Web UI: `npm test` in `web-ui/` (Vitest), counted separately in [TESTING.md](TESTING.md).

## What the gateway tests cover

- Handler classes, called directly with a mocked request: `ExecutionHandlersTest`,
  `ScriptAndPackageHandlersTest`, `MonitoringHandlersTest`, `AuthSessionRoleBindingTest`.
  `handleSearchPyPI` and `handleGetPyPIInfo` are covered by the live suite and, for the search itself,
  `PyPISearchTest`. `RoleGateTest` covers the role gate on the routes that change something.
- Security: `CsrfProtectionTest`, `Python3SecurityServiceTest`, `Python3SecurityUtilsTest`, `Python3AuditIdentityTest`,
  `RoleResolverTest`, `Python3ScriptModuleRoleGateTest`, `RunLimitTest` (the per-user run limit, 429 and Retry-After).
- Process pool and executor, against a real `python3`: `Python3ProcessPoolTest`,
  `Python3ExecutorTest`, `Python3IntegrationTest`, `BridgeNumberTypesTest` (ints come back as Integer / Long / BigInteger).
- Pure logic: `MetricsCollectorTest`, `Python3MetricsCollectorTest`, `Python3RestEndpointsUtilTest`,
  `ClientFunctionsJsonTest`.
- Designer: `CompletionPopupTest` (the autocomplete list text, insertion, list width and description HTML),
  `DiagnosticsLogColumnsTest` (the Diagnostics log's Time and Level widths in the dialog's fonts and at 2x, a message's
  line break drawn as `\n`) and `SourceEncodingTest` (the compiled classes keep the sources' non-ASCII literals).
- Not unit-tested: route mounting in `Python3RestEndpoints`, `GatewayHook` lifecycle beyond
  `GatewayHookAsyncStartupTest`, and the whole Designer UI.

## Generate the report

```bash
./gradlew --no-daemon test --rerun-tasks jacocoTestReport
# gateway/build/reports/jacoco/test/html/index.html
# gateway/build/reports/jacoco/test/jacocoTestReport.xml
```

Versions of the test stack are pinned in `gradle/libs.versions.toml`.
