# Builder report: Python 3 module 5.0.1 (GAS-470, GAS-583, GAS-588)

Branch `cloud/python3-5.0.1`, made from `origin/main` 816c501 (the 5.0.0 release). Built and tested in a cloud session.

## What changed

| Commit | Ticket | What |
| --- | --- | --- |
| `14e34d2` Merge cloud/2027-gas-470 | GAS-470 | `-Ptarget2027` two-file build, the rig choosing and checking the file for the image, `tests/refusal.js`, Live2027 Suites row |
| `2d5f454` fix(rest) | GAS-583 | Run limit per signed-in user, 429 with `Retry-After`; the web page sends one session-token request |
| `eb1a6a6` fix(hooks) | GAS-588 | pre-commit: stale `cd python3-integration` / `cd -` pair and `./gradlew compileJava` removed |
| `a1190f4` release | | Version 5.0.1 in `build.gradle.kts` (syncVersion propagated it), CHANGELOG 5.0.1 dated 25/12/2026 |
| `0d66e7f` docs | | Test counts, unit coverage |
| `0f58be1` docs | GAS-470 | `docs/IGNITION-2027.md` |

### GAS-470: merge and conflicts

`cloud/2027-gas-470` (tip 1268376) was cut from the unsquashed 5.0.0 history (fb10ad6); main carries 5.0.0 squashed, so the
merge base is 8190c12 and a plain merge conflicted in 20 files that were the same 5.0.0 work on both sides. Resolution: the
merge commit takes main's tree and applies only the branch's own three commits (`git diff fb10ad6 1268376`, three-way). Its
second parent brings the unsquashed 5.0.0 commits into this branch's history; the tree differs from 816c501 only by the files in
the table above. Conflicts in that diff:

- `docs/TESTING.md` Suites: 5.0.0's signed-file commands kept. `Python3-*[0-9].modl` also matches `Python3-5.0.1-ignition2027.modl`
  (it ends in a digit), so with both files in `build/` the 8.3 rows (Live, Designer, Vision) would get two names. They now read
  `PY3_MODL=$(ls build/Python3-*[0-9].modl | grep -v -- -ignition2027)`: still 5.0.0's command, picking the 8.3 file by name.
  Live2027 is `PY3_MODL=$(ls build/Python3-*-ignition2027.modl) IGNITION_IMAGE=inductiveautomation/ignition:2027.2.0-beta4 node tests/run.js`.
  The branch's Release/Release2027 rows are dropped: on main, Live is the signed run.
- `tests/run.js`: main's wait for a ready Python and single run kept; the branch's one-file-a-minute pacing dropped (its
  cause, 429 on `/auth/session`, was fixed by 5.0.0's 832a5ad and by GAS-583).
- `tests/rig.js`: main's `mkTmp` cleanup kept alongside the branch's `findModl(wrong)` and `requiredMajor`; exports joined.

### GAS-583

- `RoleResolver.getUserKey` reads `<identity provider>/<user name>` from the gateway web session (the same `WebUiSession` the
  role check reads). `getClientId` is `user:<that>`, or `addr:<remote address>` for a caller with no gateway session.
- The limit leaves the access callback (which can only grant or refuse; a refusal thrown from it reached the caller as 500) for
  `runLimited()` around the six run handlers: 429, `Retry-After` = whole seconds to the end of that caller's minute, error body.
- `web-ui/src/utils/api.ts`: `initSession` shares one in-flight promise, so concurrent `ensureToken` calls send one request.

Live test `tests/suites/run-limit.test.js` (two Py3Author users, one address; and a count of `POST /auth/session` as the page
opens), shown to fail without the fix on the pre-fix build of this branch: test 1 got HTTP 500 for the runs (8 times in the
output), test 2 counted 3 session requests. With the fix both pass. Also `RunLimitTest.java` (3) and `api.test.ts` (4 session
requests before the fix, 1 after). `tests/lib/users.js`: `ensureRole`, and the role tick scoped to the dialog's
`#groups-input-group` (the users grid behind it can show the same role name: strict-mode failure found on the first run).

### GAS-588

With `OLDPWD` unset: the old hook ran `./gradlew compileJava`, then exited 1 with `line 81: cd: OLDPWD not set`; the new hook
exits 0 and runs no Gradle. The hook comment says why there is no compile step.

## Runs (all on this branch, unsigned)

Unsigned files are acceptable for this builder run only: the cloud session has no signing keystore. The recorded Suites commands
need the signed files (`PY3_MODL=$(ls build/Python3-*[0-9].modl ...)`); Live and Live2027 were run with `PY3_MODL` unset, the
rig's unsigned path (`-Dignition.allowunsignedmodules=true`), with `PY3_RIG_PROXY=$HTTPS_PROXY` and `PY3_RIG_CA` for the
sandbox's TLS proxy. ciopfs and `/dev/fuse` were present, so the case-insensitive test ran. Maven Central answered 429, so a local
`~/.gradle/init.d/mirror.gradle` (not committed) put the Google Cloud mirror first; IA's Nexus also had to go ahead of the
plugin portal, because a 429 from Central through the portal's redirect ends resolution before the project's own Nexus entry.

| Run | Commit | Result |
| --- | --- | --- |
| `./gradlew clean build` (8.3 file) | a1190f4 | BUILD SUCCESSFUL; `requiredIgnitionVersion` 8.3.0 |
| `./gradlew build -Ptarget2027` (no clean) | a1190f4 | BUILD SUCCESSFUL; `requiredIgnitionVersion` 2027.2.0 |
| Unit `./gradlew --no-daemon test --rerun-tasks` | a1190f4 | 626 passed, 0 skipped, 0 failed |
| Web `cd web-ui && npm test` | a1190f4 | 52 passed |
| Rig `node --test tests/rig.fingerprint.test.js tests/rig.tmp.test.js` | a1190f4 | 8 passed |
| Live `node tests/run.js` on 8.3.10 | a1190f4 | exit 0: 92 passed (main 87, offline 3, download 2), 0 skipped |
| Live2027 `IGNITION_IMAGE=…:2027.2.0-beta4 node tests/run.js` | a1190f4 | exit 0: 92 passed (87, 3, 2), 0 skipped |
| `node tests/refusal.js` (2027 file on 8.3.10) | a1190f4 | PASS: route 404, log "requires Ignition 2027.2.0 … not compatible with Ignition 8.3.10" |
| `IGNITION_IMAGE=…:2027.2.0-beta4 node tests/refusal.js` (8.3 file on 2027) | a1190f4 | PASS: route 404, log "requires Ignition 8.3.0 … not compatible with Ignition 2027.2.0-beta4" |
| `run-limit.test.js` + `permissions.test.js`, pre-fix build | 14e34d2 + test | FAIL as expected (500s; 3 session requests) |
| the same, with the fix | 2d5f454 | 6/6 passed |

Commits after a1190f4 change docs only. Not run: Designer and Vision suites (not asked), and anything signed.

## Before release

Sign both files at HEAD (`modules/sign-cloud-build.sh`), then run and mark Live, Live2027, Designer and Vision on the signed
files: no pass is recorded for this run.
