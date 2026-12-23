# Contributing to Python3 Integration Module

Thank you for your interest in contributing! Please see the shared contributing guide for all standards and processes:

**[Shared Contributing Guide](/modules/CONTRIBUTING.md)**

## Module-Specific Notes

- Python3 scripting engine integrates CPython via subprocess
- Test with `./gradlew test` — JaCoCo threshold is 0.50
- Frontend: `cd web-ui && npm test`
- Live suites: `node tests/run.js` (Docker and Node only); see `docs/TESTING.md`
