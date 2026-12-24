# Release checklist

A release is justified only by the charter's Maintenance Policy ([PROJECT_CHARTER.md](PROJECT_CHARTER.md)).

1. Bump `version = "..."` in `build.gradle.kts` (the only place; `syncVersion` runs in every build and updates the
   README badge, `web-ui/package.json`, `version.properties` and the Designer fallback).
2. Add a `CHANGELOG.md` entry. Update [CODE_COVERAGE.md](CODE_COVERAGE.md) if tests or features changed, and
   [../SECURITY.md](../SECURITY.md) for anything security-relevant.
3. `./gradlew --no-daemon clean test` and `(cd web-ui && npm test)` pass.
4. `./gradlew assemble`, then `node tests/run.js` passes with no skips on a machine whose containers can reach the
   internet (see [TESTING.md](TESTING.md)). Re-check any test you changed by breaking the behaviour it covers.
5. [TESTING.md](TESTING.md) matches what the suites do; every doc statement is true of the code being released.
6. Sign the module with the maintainer's key, tag, and attach `Python3-<version>.modl` to a GitHub release.
