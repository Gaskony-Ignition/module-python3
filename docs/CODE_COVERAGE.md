# Code Coverage Report

**Generated:** 24/12/2026, from a clean `./gradlew --no-daemon test --rerun-tasks` (which writes `jacocoTestReport`) at v5.0.0
**Tool:** JaCoCo 0.8.16 (`jacoco { toolVersion }` in `gateway/build.gradle.kts`)

These are unit-test numbers only. The live suites (a real gateway and browser) are described in
[TESTING.md](TESTING.md), with the action inventory; they are not part of this coverage figure.

## Current coverage (gateway scope)

| Metric | Missed | Covered | Percentage |
|--------|--------|---------|------------|
| Instructions | 9,701 | 15,950 | 62.2% |
| Branches | 1,203 | 1,188 | 49.7% |
| Lines | 2,215 | 3,608 | 62.0% |
| Methods | 180 | 509 | 73.9% |

The build fails below 50% instruction coverage (`jacocoTestCoverageVerification`).

**Tests run:** 620, all passing: 595 gateway (44 test classes), 25 designer (6 classes), 0 common, 0 client (24/12/2026).
Web UI: `npm test` in `web-ui/` (Vitest), counted separately in [TESTING.md](TESTING.md).

## What the gateway tests cover

- Handler classes, called directly with a mocked request: `ExecutionHandlersTest`,
  `ScriptAndPackageHandlersTest`, `MonitoringHandlersTest`, `AuthSessionRoleBindingTest`.
  `handleSearchPyPI` and `handleGetPyPIInfo` are covered by the live suite and, for the search itself,
  `PyPISearchTest`. `RoleGateTest` covers the role gate on the routes that change something.
- Security: `CsrfProtectionTest`, `Python3SecurityServiceTest`, `Python3SecurityUtilsTest`, `Python3AuditIdentityTest`,
  `RoleResolverTest`, `Python3ScriptModuleRoleGateTest`.
- Process pool and executor, against a real `python3`: `Python3ProcessPoolTest`,
  `Python3ExecutorTest`, `Python3IntegrationTest`.
- Pure logic: `MetricsCollectorTest`, `Python3MetricsCollectorTest`, `Python3RestEndpointsUtilTest`,
  `ClientFunctionsJsonTest`.
- Not unit-tested: route mounting in `Python3RestEndpoints`, `GatewayHook` lifecycle beyond
  `GatewayHookAsyncStartupTest`, and the whole Designer UI.

## Generate the report

```bash
./gradlew --no-daemon test --rerun-tasks jacocoTestReport
# gateway/build/reports/jacoco/test/html/index.html
# gateway/build/reports/jacoco/test/jacocoTestReport.xml
```

Versions of the test stack are pinned in `gradle/libs.versions.toml`.
