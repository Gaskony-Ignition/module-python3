# Review: Python 3 module 5.0.1 (GAS-583, GAS-588, GAS-470)

Independent review of `cloud/python3-5.0.1` at df8ff07 against `main` 816c501 (tag v5.0.0). The reviewer did not write the
branch. Read: `docs/reviews/builder-5.0.1.md`, the repo `CLAUDE.md`, `docs/PROJECT_CHARTER.md`, workspace `modules/CLAUDE.md`
(two-file release, test gate, suite commands picking files by name) and the global test rules.

## Verdict: FAIL

Two blocking findings. B1 (the release README gate fails on stale screenshots) is not a wording or count fix, so the
reviewer did not fix anything on `cloud/python3-5.0.1` and the BUILD phase (part 2) was not run: the brief stops at a failed
`readme-gate.sh`.

The code itself is sound: the run limit counts the signed-in user, answers 429 with a correct `Retry-After`, and its live test
fails when the fix is broken (break-check below). The merge lost nothing from either side.

## Blocking

**B1. `modules/readme-gate.sh .` fails: 9 screenshots pre-date a UI-source change.** Run from workspace-ignition a01ca97
after `git fetch --tags` (compares against v5.0.0 = 816c501):

```
UI source changed since v5.0.0 but these screenshots pre-date it:
  docs/images/designer-autocomplete.png ... docs/images/script-library.png (all 9)
README gate failed with 1 issue(s).
```

The file that sets it off is `web-ui/src/utils/api.ts` (GAS-583, the shared `initSession` request, `api.ts:31-45`). The
`DesignerHook.java` and `Sidebar.tsx` changes are version-only, and the gate ignores those. The api.ts change has no visible
effect, but the gate cannot tell, and the brief says to stop on a failed gate without loosening it. Fix: recapture the pictures
with the committed capture scripts (the readme-refresh skill: the four gateway pages and the five Designer pictures). Or the
owner confirms the UI is unchanged and releases with `--skip-readme-check`. That is the owner's decision, not a cloud session's.
The other gate checks pass: sections, README updated, no orphan images, no narrated history.

**B2. The Suites commands pick their signed file by a glob, not by its exact name** (`docs/TESTING.md:11,12,16,17`).
`PY3_MODL=$(ls build/Python3-*[0-9].modl | grep -v -- -ignition2027)` keeps out the 2027 file and the `.unsigned` twin, but it
still matches every older version's signed file left in `build/`. `sign-cloud-build.sh` writes into `<module>/build` with no
clean, so leftover files are possible. Shown with `build/` holding `Python3-5.0.0.modl`, `Python3-5.0.1.modl`, the 2027 file
and the unsigned twin: `PY3_MODL` becomes the two lines `build/Python3-5.0.0.modl` and `build/Python3-5.0.1.modl`. Live2027's
`ls build/Python3-*-ignition2027.modl` has the same problem.

The merge dropped the 2027 branch's exact-name form (`git show 1268376:docs/TESTING.md`, the Release and Release2027 rows):
`PY3_MODL=build/Python3-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts).modl`, plus `-ignition2027.modl` for 2027. It
should be used in all four rows, and `docs/IGNITION-2027.md:17-18` should say the same. This is a docs-only fix. No pass has
been recorded for 5.0.1, so changing the commands costs nothing.

## Not blocking

- **N1. A signed-in author can step outside their per-user count** (`Python3RestEndpoints.java:161-168`, `:231`;
  `Python3SecurityService.java:289`). The session token holds no user (`timestamp|mode|random`) and lasts 8 h, and
  `isGatewayAuthenticated` accepts the Bearer token on its own. A request that sends the token but not the session cookie
  is therefore counted as `addr:<remote address>`, a second 100 runs a minute for each source address. On a shared proxy,
  one such caller can also use up the address count for every other cookie-less caller there. Signed-in users with cookies,
  which includes the web page, cannot be locked out by another user: their key is `user:<idp>/<name>`. 5.0.0 counted every
  caller this way, so nothing is weaker than before. Found by reading the code, not run live. Fix: put the user in the token
  payload and count by it.
- **N2. Pre-existing: the eviction changes the map from inside `computeIfAbsent`** (`Python3RestEndpoints.java:187-192`).
  `ConcurrentHashMap` does not allow this, and it can throw `IllegalStateException` ("Recursive update"). The eviction only
  runs at 10,000 keys. It now runs in the handler, so a throw reaches the caller as a failed run. Clearing half the keys also
  resets those callers' counts.
- **N3. Nit: `allowRequest` and `retryAfterSeconds` take the lock separately** (`:196-197`). Another thread with a later clock
  can reset the window between the two calls, which gives a `Retry-After` of up to 61 s. Harmless.
- **N4. The live test checks the 429 on `/exec` only.** The other five wrapped routes (`eval`, `call-module`, `call-script`,
  `check-syntax`, `example`; `:748-847`) are covered by reading the code and by `RunLimitTest`'s test of the wrapper, not by
  a live request each.
- **N5. Narrated history in docs.** The gate at a01ca97 does not catch it, but REPO-STANDARD asks docs to say what is, not
  how it got here. Examples: `docs/reviews/builder-5.0.1.md:3` ("made from"), `:18` ("was cut from"), and
  `docs/IGNITION-2027.md:37-41` (break 2, "An earlier 2027 run … was dropped"). Today's `readme-gate.sh` has no "made from"
  or "cut from" phrase, so these pass it.
- **N6. GAS-588's hook has no automated test.** Checked by hand: with `OLDPWD` unset, the 5.0.0 hook runs `./gradlew
  compileJava` and then exits 1 (`line 81: cd: OLDPWD not set`). The new hook exits 0 and runs no Gradle.

## What was checked

- **Who is counted:** `user:<identity provider>/<user name>` from the gateway web session, the same `WebUiSession` that the
  role check reads (`RoleResolver.getUserKey`). The fallback is `addr:<remote address>`. The two prefixes keep users and
  addresses in separate counts.
- **When the limit applies:** only after the route's access check, so unauthenticated calls are not counted. The same six
  routes as 5.0.0 (`checkExecutePermission` is on six routes on both sides). `completions` is not counted, as before.
- **The refusal:** status 429, `Retry-After` set to the whole seconds left in that caller's minute (at least 1),
  `{"success":false,"error":"Rate limit exceeded: at most 100 runs a minute per user. Try again in N s."}`, and the security
  headers. The 500 that 5.0.0 returned from the access callback is gone.
- **Thread safety:** each counter is changed under its own lock, inside a `ConcurrentHashMap`. See N2 and N3.
- **Web page:** `initSession` shares one in-flight promise and clears it in `finally`, so a later refresh still sends a new
  request.
- **Merge `14e34d2` (parents 816c501, 1268376):** main's tree plus the 2027 branch's own diff (`git diff fb10ad6 1268376`).
  The changed lines, compared file by file, match for `CHANGELOG.md`, `README.md`, `build.gradle.kts` and `tests/refusal.js`.
  `tests/rig.js` differs only in that the exports also keep main's `makeTrustStore`. Left out of the merge: `tests/run.js`'s
  one-file-a-minute pacing (no longer needed now that GAS-583 is in) and the Release rows in `TESTING.md` (see B2). Nothing
  from main is lost: the tree differs from 816c501 only in the 24 files of this release.
- **TESTING.md:** the inventory has 172 rows (133 Live, 38 Designer, 1 Vision), all covered, matching the "172 actions" line.
  The two new rows name `tests/suites/run-limit.test.js`, which exists. The counts (Live 92 = 87+3+2, Unit 626, Web 52) match
  this review's runs.
- **CHANGELOG 5.0.1:** dated 25/12/2026. It names GAS-470, GAS-583 and GAS-588 and matches the code, including "three as the
  page opened": the break-check counted 3.
- **Charter:** a bug-fix and platform-support release. Nothing on the won't-do list, and no management surface added to the
  Designer.

## Runs (reviewer, this sandbox, unsigned)

| Run | Result |
| --- | --- |
| `./gradlew clean build` at df8ff07 (JDK 17) | BUILD SUCCESSFUL; 626 unit tests: 601 gateway, 25 designer, 0 skipped, 0 failed |
| `cd web-ui && npm test` | 52 passed |
| `PY3_RIG_PROXY=$HTTPS_PROXY PY3_RIG_CA=/root/.ccr/ca-bundle.crt node tests/run.js`, 8.3.10, unsigned | exit 0: 92 passed (main 87, offline 3, download 2), 0 skipped; ciopfs and `/dev/fuse` present, so the case-insensitive folder-rename test ran and passed |
| `bash modules/readme-gate.sh <module>` (workspace a01ca97, tags fetched) | FAIL (B1) |
| Live2027, `tests/refusal.js` | not run by the reviewer |

### Break-check of `tests/suites/run-limit.test.js`

Each break was built from df8ff07 in a scratch worktree (never committed) and run with
`TEST_FILE=run-limit.test.js node tests/run.js` on 8.3.10.

| Break | Result |
| --- | --- |
| A: `getClientId` ignores the user (per-address counting, as in 5.0.0) and B: `initSession` sends its own request every time (one build) | exit 1, 0/2 passed. Test 1: `the second user's run: 429 … Try again in 60 s.` Test 2: `session requests while the page opened: 3` |
| C: the 429 sent without `Retry-After` | exit 1, test 1 failed: `Retry-After: null` |
| No break (the full run above) | both tests pass |

Each test fails when its behaviour is broken and passes when it is not, so neither is green by construction.

## Before release

Fix B1 (recapture the screenshots, or the owner's own decision on the skip) and B2 (the exact-name Suites commands). Then
rerun the README gate and the BUILD phase on the new tip. N1 is worth a ticket.
