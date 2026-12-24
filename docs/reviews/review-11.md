# Review 11 (GAS-468): Python 3 module 5.0.0, candidate `cloud/gas-467-r10` at `09c2bb9`

Independent reviewer; I wrote none of this code. Draft in progress: verdict and runs are filled in as they finish.

**Verdict: PENDING** (live runs in progress)

## 1. Branch shape

- `git diff --stat origin/cloud/gas-467 b65e64f` is empty: after the first three commits (`2bd3433`, `5a40d4b`, `b65e64f`)
  the tree is byte-identical to `cloud/gas-467` (`ea5727f`). `origin/main` (`98f6663`) is an ancestor. PASS.
- `git diff origin/cloud/gas-467 origin/cloud/gas-467-r10` touches only `CHANGELOG.md`, `docs/TESTING.md`,
  `docs/reviews/builder-r10.md`, `gateway/.../Python3RestEndpoints.java`, `tests/run.js`, `tests/suites/web-scripts.test.js`:
  the three review-10 items and the builder report. Seven commits, no WIP. PASS.

## Runs (in progress)

Throwaway `inductiveautomation/ignition:8.3.10` in Docker 29.10.2 on this cloud machine, unsigned build of `09c2bb9`
(`./gradlew assemble`, sha256 `e748db4b…`), `PY3_RIG_PROXY`/`PY3_RIG_CA` set, ciopfs and `/dev/fuse` present, `TEST_FILE`
naming the seven main-gateway suite files (the builder's route).

| Run | Code | Result |
| --- | --- | --- |
| L1 (11:01–11:06 UTC) | `09c2bb9` | 85/85, 0 skipped, exit 0 |
| L2 (11:09–11:14 UTC) | `09c2bb9` | 85/85, 0 skipped, exit 0 |
| L3 (11:14–11:19 UTC) | `09c2bb9` | 85/85, 0 skipped, exit 0 |
