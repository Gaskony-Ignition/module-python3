# Builder report: review 10 fixes (GAS-468), Python 3 module 5.0.0

Branch `cloud/gas-467-r10`, made from `main`. `cloud/gas-467` (tip `ea5727f`) is untouched.

## What changed

| Commit | What |
| --- | --- |
| `feat!: Python 3 module 5.0.0 …` | The product and unit/web tests from `cloud/gas-467`, squashed (no changes) |
| `test: live suites …` | `tests/` from `cloud/gas-467`, squashed (no changes) |
| `docs: 5.0.0 changelog …` | docs, README, CHANGELOG, SECURITY, CLAUDE.md, issue templates from `cloud/gas-467`, squashed (no changes) |
| `docs(testing): … (README gate)` | Review item 1 (N33) |
| `fix(rest): the web page's session token is not counted against the run limit` | Review item 2: the cause, in the product, plus its live test, CHANGELOG and TESTING inventory |
| `test(rig): start the main suites once the module's Python is ready` | A second, separate flake found during the 10 runs, in the harness |
| `docs(reviews): builder report for review 10` | This file |

After the first three commits the tree is byte-identical to `origin/cloud/gas-467` (`git diff --quiet` checked).
`git diff origin/cloud/gas-467 cloud/gas-467-r10` therefore shows only: `docs/TESTING.md`, `CHANGELOG.md`,
`gateway/.../Python3RestEndpoints.java`, `tests/suites/web-scripts.test.js`, `tests/run.js` and this report.

### 1. README gate (N33)

`bash modules/readme-gate.sh` failed on `docs/TESTING.md:33` (run history). TESTING.md now states what is, with no run history:
the Counts line keeps the counts only; "Status: … was run by the GAS-468 review (review 7) …" became what the rig does with any
signing key; "two consecutive runs passed 21/21" and "3/3" are gone; the Vision section's "The suite's first run found …" now
states the fact (without `@RpcDelegate.RunsOnClient` the router refuses every Vision call). The gate passes. CHANGELOG.md has a
`## [5.0.0] - 23/12/2026` entry (now with the item 2 fix under Fixed).

### 2. The intermittent rename failure: cause and fix (product)

**Cause (product).** `POST /auth/session`, which the web page calls on every load, used `checkExecutePermission`, so it
counted against the 100-a-minute run limit. That limit is kept **per client address** (`getClientId` = remote address), so
everything from one address shares one counter. In the live suite, the browser and the suites all come from `127.0.0.1`; on a
site it is every user behind one reverse proxy. When the minute's count was full, the page was refused its token (HTTP 500,
"Rate limit exceeded"); `apiToken` and `csrfToken` stayed null; the rename's `POST /scripts/save` then failed its CSRF check, the
tree showed a toast, and the file never appeared. That is exactly the reported symptom ("the renamed file did not appear within
60 s", and the move test after it failing for want of that file).

**Evidence.**
- Baseline, unchanged code, 10 main-gateway runs (`r01`–`r10`): all passed, but the gateway log shows `Rate limit exceeded
  for client: 127.0.0.1 … route-path=/auth/session` in 3 of the 9 logged runs (r05 ×2, r07 ×3, r09 ×2; r01's log was not
  captured). Audited `/auth/session` calls from 127.0.0.1 in the minute of each refusal: 97, 103 and 103 (r05 08:38, r07
  08:47, r09 08:56): the web suites alone run at the limit. The page often asks for 2–3 tokens within milliseconds at load
  (concurrent `ensureToken` calls before the first answer), which pushes it over. In those three runs the refusal landed on a
  test that did not save, so they passed; in the reviewer's run 2 it landed on the pencil rename.
- Deterministic reproduction: a new live test (`web-scripts.test.js`, "a page opened after 100 runs in a minute from the same
  address still renames a script") fills the minute with real `POST /eval` calls from the same address until one is refused,
  then opens the page and renames with the pencil, checking the file on disk. On the unfixed build it failed (`pre02`):
  `timed out waiting for the renamed file; the page's banner: The gateway did not issue a session (HTTP 500).`

**Fix.** `/auth/session` now uses `checkSessionPermission`: a gateway login, not counted against the run limit (issuing a
token runs no Python; the handler still checks roles). `exec`, `eval`, `call-module`, `call-script`, `example` and
`check-syntax` are still limited. The new test leaves the limit as it found it (it waits for the minute to pass before ending).

**Break-check.** With the fix reverted (`checkExecutePermission` back on `/auth/session`) and the module rebuilt, the new test
fails again: see "Runs".

### 3. A second flake found while running (harness)

Fixed-build run `f06` failed `exec-timeout.test.js` test 1 with "Python 3 is still starting; try again in a few seconds."
The gateway log: the pool started initialising at 09:38:09.144 and the test's exec arrived at 09:38:09.151. The rig started the
suites as soon as the module's route answered, but the module finds (here: downloads, through the proxy) its Python and starts
the pool after that, so the first suite raced the download. Cause in the harness: `tests/run.js` now logs in and waits for
`GET /status` to leave `starting`, and stops the run with the module's reason if it is not `ready`. This is a wait on a
definite readiness condition, not a retry or a longer test timeout; no assertion changed.

## Runs

All on this cloud machine: Docker 29.10.2, `inductiveautomation/ignition:8.3.10`, unsigned build
(`./gradlew assemble`), `PY3_RIG_PROXY`/`PY3_RIG_CA` set (the module downloads its own Python through the proxy), ciopfs and
`/dev/fuse` present from r02 on (installed for this run). Main gateway only, as the Suites table's Live command does it but
with `TEST_FILE` naming all seven main-gateway suite files: the flake is on the main gateway, and the offline and download
gateways were not changed. `KEEP_GATEWAY=1` so the gateway log could be read after each run; each container was removed after.

| Runs | Code | Result |
| --- | --- | --- |
| r01–r10 | as `cloud/gas-467` | r01 83/84 (1 skipped: ciopfs not yet installed), r02–r10 84/84, exit 0. `/auth/session` refused for rate limit in r05, r07, r09 |
| pre01, pre02 | unfixed build + new test, `TEST_FILE=web-scripts.test.js` | the new test FAILED (above); the other 12 passed |
| fix01 | fixed build, `TEST_FILE=web-scripts.test.js` | 13/13 |
| f01–f07 | fixed build, before the rig fix | 85/85 except f06 (84/85, the "still starting" race above). Stopped after f07 to rerun on the final code |
| g01–g10 | final code (fix + rig wait) | 85/85 each, exit 0, none skipped (10 of 10). No `/auth/session` refusals |
| break | final code with the fix reverted, `TEST_FILE=web-scripts.test.js` | the new test FAILED, the other 12 passed: `timed out waiting for the renamed file; the page's banner: The gateway did not issue a session (HTTP 500).` Gateway log: `/auth/session` refused for rate limit 9 times. Fix restored and the module rebuilt after |
| unit | `./gradlew --no-daemon test --rerun-tasks` | 620 tests, 0 failures, 0 errors, 0 skipped (JUnit XML), exit 0 |

No `/auth/session` refusals in any fixed run; `/api/v1/eval` refusals in them are the new test filling the limit on purpose.

## Not done

- **No signing and no release run**: nothing was signed here; the Release suite and `test-mark.sh` records are for the
  workstation.
- **Offline and download gateways, Designer, Vision, Web and Rig suites were not run**: none of their code changed. The full
  `node tests/run.js` (three gateways) was not run; the 10+10 runs were of the main gateway's seven files.
- **The page asks for 2–3 session tokens at once on load** (concurrent `ensureToken` before the first answer). Harmless now
  that tokens are not rate-limited, so left alone (smallest change).
- **The run limit itself is still per address**, so users behind one proxy share 100 runs a minute; a rate-limit refusal is
  answered as HTTP 500, not 429. Both are pre-existing and outside this review; worth a ticket.
- `docs/CODE_COVERAGE.md` is unchanged: no unit test was added (the change is covered by the live test).
