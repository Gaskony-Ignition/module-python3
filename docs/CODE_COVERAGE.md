# Code Coverage Report

**Generated:** 11/12/2026, from a clean `./gradlew test --rerun-tasks` at v4.6.8
**Tool:** JaCoCo 0.8.16 (`jacoco { toolVersion }` in `gateway/build.gradle.kts`)

These are unit-test numbers only. No test drives a real gateway, browser or Designer; see
[TESTING.md](TESTING.md) for the action inventory.

## Current coverage (gateway scope)

| Metric | Missed | Covered | Percentage |
|--------|--------|---------|------------|
| Instructions | 10,720 | 15,450 | 59.0% |
| Branches | 1,176 | 1,036 | 46.8% |
| Lines | 2,604 | 3,459 | 57.1% |
| Methods | 196 | 520 | 72.6% |

The build fails below 50% instruction coverage (`jacocoTestCoverageVerification`).

**Tests run:** 646, all passing: 636 gateway (40 test classes), 10 designer (3 classes), 0 common.
Web UI: `npm test` in `web-ui/` (Vitest), counted separately in [TESTING.md](TESTING.md).

## What the gateway tests cover

- Handler classes, called directly with a mocked request: `ExecutionHandlersTest`,
  `ScriptAndPackageHandlersTest`, `MonitoringHandlersTest`, `AuthSessionRoleBindingTest`.
  The `shell-interactive/*` handlers, `handleSearchPyPI`, `handleGetPyPIInfo` and
  `handleGetPrometheusMetrics` have no test.
- Security: `CsrfProtectionTest`, `IpWhitelistTest` (including the `X-Forwarded-For` trusted-proxy
  rules), `Python3SecurityServiceTest`, `Python3SecurityUtilsTest`, `Python3AuditIdentityTest`,
  `RoleResolverTest`, `Python3ScriptModuleRoleGateTest`.
- Process pool and executor, against a real `python3`: `Python3ProcessPoolTest`,
  `Python3ExecutorTest`, `Python3IntegrationTest`.
- Pure logic: `CircuitBreakerTest`, `AlertManagerTest`, `MetricsCollectorTest`,
  `Python3MetricsCollectorTest`, `PrometheusExporterTest`, `Python3RestEndpointsUtilTest`.
- Not unit-tested: route mounting in `Python3RestEndpoints`, `GatewayHook` lifecycle beyond
  `GatewayHookAsyncStartupTest`, and the whole Designer UI.

## Generate the report

```bash
./gradlew --no-daemon test --rerun-tasks jacocoTestReport
# gateway/build/reports/jacoco/test/html/index.html
# gateway/build/reports/jacoco/test/jacocoTestReport.xml
```

Versions of the test stack are pinned in `gradle/libs.versions.toml`.
