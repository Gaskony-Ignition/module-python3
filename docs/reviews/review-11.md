# Review 11 (GAS-468): Python 3 module 5.0.0, candidate `cloud/gas-467-r10` at `09c2bb9`

Independent reviewer: I wrote none of this code. Read: the repo's `CLAUDE.md` and `docs/TESTING.md`, the workspace's
`modules/CLAUDE.md`, and the `reviewing-code` and `security-checking` skills. No code or candidate branch was changed;
the only local edit was the one-line break check below, reverted before the build that the unit tests ran on.

## Verdict: **PASS**

The three things review 10 held on are fixed: the README gate passes (N33), the intermittent rename failure has a cause in
the product, a fix, and a live test that fails without the fix (I reran the break check), and the WIP commits are squashed
into seven clean commits whose first three reproduce `cloud/gas-467` exactly. Three live runs of the main-gateway suites on
the final code passed 85/85 each with none skipped; unit 620/620, web 51/51, rig 8/8. The session-route change is safe: no
login is still 401, the role check still runs, and a new token does not get past the run limit (probed live). The findings
below are all Low or Nit; none blocks 5.0.0. N34 and N35 are worth a ticket.

## 1. Branch shape: PASS

- `git diff --stat origin/cloud/gas-467 b65e64f` is empty: after the first three commits (`2bd3433`, `5a40d4b`, `b65e64f`)
  the tree is byte-identical to `cloud/gas-467` (`ea5727f`). `origin/main` (`98f6663`) is an ancestor of the candidate.
- `git diff origin/cloud/gas-467 origin/cloud/gas-467-r10` touches only `CHANGELOG.md`, `docs/TESTING.md`,
  `docs/reviews/builder-r10.md`, `gateway/.../Python3RestEndpoints.java`, `tests/run.js` and
  `tests/suites/web-scripts.test.js`: the three review-10 items and the builder report. Seven commits, no WIP.

## 2. `/auth/session` on `checkSessionPermission`: PASS

Code: `Python3RestEndpoints.java:259` (new method: `isGatewayAuthenticated` only) and `:717` (the route). Every route that runs
Python (`exec`, `eval`, `call-module`, `call-script`, `example`, `check-syntax`; `:725`–`:821`) still uses
`checkExecutePermission`.

- **Roles still checked.** `ExecutionHandlers.handleCreateSession` (`ExecutionHandlers.java:84`–`117`) checks the login
  again, then reads roles from the `WebUiSession` (`RoleResolver.getRoles`) and returns 403 with no token when the caller has
  no author role. Unchanged by this branch. `permissions.test.js` (refuses a user without a role, 403) passed in all three runs.
- **No run-limit bypass.** The limiter is keyed by remote address (`getClientId`, `:183`), not by token, so a new token does
  not reset it. Live probe on the fixed build (my own script, not in the repo), after filling the minute with `/eval`:
  200 tokens were issued in the limited minute; `/eval` with a fresh one was refused (500, gateway log "Rate limit
  exceeded … route-path=/api/v1/eval"), and so was `/exec` from the page (log: `route-path=/api/v1/exec`).
- **No permission bypass.** No login: 401. A bearer token with no gateway session cannot mint another one: 403 (roles come
  only from the web session, so a token cannot renew itself past its 8 hours). Issuing a token runs no Python.
- **The new live test is real.** `web-scripts.test.js:186`: saves `wt_busy`, sends real `POST /eval` calls from the same
  address until one answers "Rate limit exceeded" (fails if 150 are all accepted), loads the page fresh, renames with the
  pencil, and checks `wt_busy2.py` appears and `wt_busy.py` is gone on the gateway's disk; it waits for the minute to pass
  before ending so later suites are not affected.
- **Break check, rerun by me.** With `checkSessionPermission` replaced by `checkExecutePermission` on the route and the module
  rebuilt, `TEST_FILE=web-scripts.test.js`: 12/13, the new test failed with `timed out waiting for the renamed file; the
  page's banner: The gateway did not issue a session (HTTP 500).` Gateway log: `/auth/session` refused for rate limit 9 times
  (and `/api/v1/eval` 22). The fix restored and rebuilt: 13/13, no `/auth/session` refusals. This matches the builder's report.

## 3. Harness wait in `tests/run.js`: PASS

`tests/run.js:21`–`32`, `:61`–`62`: logs in as the gateway admin, polls `GET /status` once a second until `state` leaves
`starting`, then throws unless it is `ready` (with the module's own reason). If it never leaves `starting` it gives up after
300 polls and throws; the throw reaches the top-level `catch` (exit 1) and `withGateway`'s `finally` removes the container.
A wait on a real readiness condition that fails when unmet; not a retry, no assertion or timeout changed.

## 4. README gate and CHANGELOG: PASS

`bash workspace-ignition/modules/readme-gate.sh module-python3` (tags fetched, compared against `v4.6.9`): mandatory
sections in order, 9 local images, screenshots newer than the UI changes, README updated, every image referenced, no narrated
history: **README gate passed**, exit 0. `CHANGELOG.md` `## [5.0.0] - 23/12/2026` has the session-token fix under Fixed and
the removals, additions and fixes of the release.

## 5. Runs

Throwaway `inductiveautomation/ignition:8.3.10` in Docker 29.10.2 on this cloud machine, unsigned build of `09c2bb9`
(`./gradlew assemble`; Maven Central answered 429, so Gradle was pointed at Google's Maven Central mirror by an init script
outside the repo), `PY3_RIG_PROXY`/`PY3_RIG_CA` set (the module downloads its own Python through the proxy), ciopfs and
`/dev/fuse` present, `TEST_FILE` naming the seven main-gateway suite files: the builder's route. Each container removed after.

| Run | Code | Result |
| --- | --- | --- |
| L1 (24/12/2026 11:01–11:06 UTC) | `09c2bb9` | 85/85, 0 skipped, exit 0 |
| L2 (11:09–11:14 UTC) | `09c2bb9` | 85/85, 0 skipped, exit 0 |
| L3 (11:14–11:19 UTC) | `09c2bb9` | 85/85, 0 skipped, exit 0 |
| BRK (11:21 UTC) | `09c2bb9` with the fix reverted, `TEST_FILE=web-scripts.test.js` | 12/13, exit 1: the new test FAILED as above |
| FIX (11:27 UTC) | `09c2bb9` rebuilt, `TEST_FILE=web-scripts.test.js` | 13/13, exit 0; then the live security probe in §2 |
| Unit | `./gradlew --no-daemon test --rerun-tasks` | 620 tests, 0 failures, 0 errors, 0 skipped (JUnit XML), exit 0 |
| Web | `cd web-ui && npm test` | 51/51 |
| Rig | `node --test tests/rig.fingerprint.test.js tests/rig.tmp.test.js` | 8/8 |

Not run here: the offline and download gateways, the Designer and Vision suites, and the Release suite on a signed module
(no Designer image and no keystore on this machine; none of their code changed since review 10).

## 6. 5.0.0 scope: PASS

- **Removed:** outside REST execution (no `admin.apikey`, `X-Python3-Admin-Key`, IP allow-list or trusted-proxy code left in
  `gateway`, `common`, `designer`, `client` or `web-ui/src`), script signing (`Python3ScriptSigner` gone), monitoring extras
  (Prometheus, alerts, circuit breaker, historical routes gone), and `standalone.html`. 35 routes mounted, matching
  `ApiEndpoints` and the docs (CLAUDE.md, README).
- **Kept:** multi-Python install (`distributions`, `distributions/install|uninstall`) and PyPI search (`packages/search-pypi`,
  `packages/pypi-info`), exercised by `rest.test.js` and `permissions.test.js` in L1–L3 with none skipped.
- **Designer scripts run:** `system.python3.*` over module RPC from the Designer Script Console and Vision (`tests/designer.js`,
  `tests/vision.js`, unchanged since review 10, where they were run). Not rerun by me.

## Findings

| # | Severity | Where | Finding |
| --- | --- | --- | --- |
| N34 | Low | `Python3SecurityService.java:35`, `:309`; `Python3RestEndpoints.java:717` | With `/auth/session` no longer counted, a signed-in author can mint tokens without bound (200 in one limited minute in the probe), each kept in `activeTokens` for 8 hours; the map has no cap and is pruned only on demand. Before, the run limit capped this at 100 a minute per address. Only role holders, who can already run any Python, can do it, so it is not a privilege issue; a cap (or reusing a live token per web session) would close it. Ticket. |
| N35 | Low | `ExecutionHandlers.java:113` | A signed-in user with no author role can now call `/auth/session` without limit; each refusal writes a WARN line to the gateway log. Log noise from an authenticated account only. Ticket with N34. |
| N36 | Nit | `workspace-ignition/modules/.claude/skills/security-checking/SKILL.md:19` | The skill says routes that "execute or mutate must enforce `checkExecutePermission`". `/auth/session` (mutates: issues a token) now does not, and neither do `scripts/save|delete` (`checkManagePermission`). The code is right; the skill's wording should say "an authenticated check, never `RouteAccess.GRANTED`; the run limit only on routes that run Python". |
| N37 | Nit | `Python3RestEndpoints.java:55` | Comment says "100 requests per minute per user"; the limiter is per address (`getClientId`, `:183`), which is what the fix's own Javadoc and the CHANGELOG say. Pre-existing. |
| N38 | Nit | `Python3RestEndpoints.java:357` via `ExecutionHandlers.java:116` | A bearer-only caller refused by `/auth/session` is told "You are signed in, but your account has none of the Ignition roles…", though the reason is that it has no web session. Refused correctly; the message misleads. |
| N39 | Nit | `docs/PROJECT_CHARTER.md:71` | The evidence column for item 6 still says "HMAC signature verified"; script signing is removed in 5.0.0. |
| N40 | Nit (pre-existing, builder noted) | `Python3RestEndpoints.java:170`; `docs/REST_API.md` | A rate-limit refusal is HTTP 500, not 429, and the run limit (100 a minute per address, shared behind a proxy) is not documented in `REST_API.md` or `SECURITY.md`. |
