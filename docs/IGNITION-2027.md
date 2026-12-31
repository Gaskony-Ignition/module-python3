# Ignition 2027 (beta)

Findings for Python 3 Integration 5.0.1 on Inductive Automation's Ignition 2027 beta (GAS-470). Ignition 2027 is a pre-release;
everything here was checked on `inductiveautomation/ignition:2027.2.0-beta4` (build b2026121423, Java 25.0.4.1), the newest 2027
beta image on Docker Hub when 5.0.1 was built, with 8.3.10 (Java 17.0.20.1) as the control. The first runs used the unsigned
files; the 5.0.1 release run then passed Live2027 on the signed 2027 file (cloud session, 28/12/2026).

## Two files

The same code and jars build one file per Ignition version. They differ only in `module.xml`'s `requiredIgnitionVersion`.

| File | Build | Requires | For |
| --- | --- | --- | --- |
| `Python3-<version>.modl` | `./gradlew clean build` | 8.3.0 | Ignition 8.3 |
| `Python3-<version>-ignition2027.modl` | `./gradlew build -Ptarget2027` (after the 8.3 build, without `clean`) | 2027.2.0 | Ignition 2027 |

Suite commands pick their file by its exact name, built from `version = "..."` in `build.gradle.kts`: the 8.3 rows
`build/Python3-<version>.modl`, the 2027 rows (Live2027, Designer2027, Vision2027) `build/Python3-<version>-ignition2027.modl`. Older versions' files and the
`.unsigned.modl` twins in `build/` are never picked, and the command exits non-zero (`test -f`) when its file is missing.

## What was checked

| Question | Answer | How |
| --- | --- | --- |
| Does it build? | Yes. No code change was needed for 2027. | `./gradlew build -Ptarget2027` after `./gradlew clean build`; both `module.xml` files read back (8.3.0 and 2027.2.0, version 5.0.1). |
| Does it load? | Yes: the module is `ACTIVE` on Platform > System > Modules. | The rig installs the 2027 file (unsigned, `-Dignition.allowunsignedmodules=true`) and reads the module's row on `/app/platform/system/modules`. |
| Does it run? | Yes: the whole live suite passed on the 5.0.1 release files. | Live2027 (`docs/TESTING.md`), 28/12/2026: 96 tests (main gateway 91, offline 3, download 2), none skipped, exit 0; the same 96 passed on 8.3.10. `docs/TESTING.md` has the current count. |
| The bundled Python runtime | Works. The 2027 image has no `python3`; the module downloads its own (the 3.11 line by default, SHA-256 pinned), starts the pool, installs and removes a second Python (3.12) with its own pool, and keeps the downloaded one as the default across a gateway restart. | `rest.test.js` (`/version`, `/status` report a running Python; distributions install/uninstall), `tests/suites-download/` (no Python configured: download at first start, then restart). |
| The Jython bridge | Works. Jython 2.7 scripts on 2027 reach `system.python3.*` and get results back. | `project-scripts.test.js`: every `system.python3` function from a Perspective event script, `callScript` from a gateway timer script and from a tag-change script, the audit record of a `callScript`. |
| The Designer and the Vision client | Work: the module's Designer features in the real 2027 Designer, and `system.python3.*` from a real 2027 Vision client's startup script, on the signed 2027 file. | Designer2027 (`tests/designer.js`) and Vision2027 (`tests/vision.js`) in `docs/TESTING.md`. |
| The wrong file | Refused, on both versions, by the platform's own version gate. | `tests/refusal.js` (see below). |

## Breaks, each with its cause

1. **The 8.3 file does not load on 2027** (nor the 2027 file on 8.3). Cause: the platform refuses a module whose required Ignition
   version is another major. The 2027 gateway logs `Module "Python 3 Integration" requires Ignition 8.3.0 (b0) and is not compatible
   with Ignition 2027.2.0-beta4 (b2026121423)`; 8.3.10 logs the mirror line for the 2027 file. The module's route answers 404.
   This is why there are two files; `tests/refusal.js` checks both directions (both pass).
2. **An earlier 2027 run of the suite was refused `POST /auth/session` with 429** and failed 27 web tests (branch
   `cloud/2027-gas-470`, before 5.0.0's last commits). Cause: the session-token call counted against the run limit, kept per
   remote address, and every suite call comes from the rig's one host. Not a 2027 difference: the same calls run on 8.3. Fixed by
   5.0.0 (the token call is not counted, 832a5ad) and 5.0.1 (the limit is per signed-in user, a refusal is 429 with `Retry-After`,
   and the page sends one token request, GAS-583), so the branch's one-file-a-minute pacing in `tests/run.js` was dropped.
3. **The rig could not see the module on the 2027 Modules page.** Cause: the page lists 20 modules at a time and 2027 has 37 of
   its own, so Python 3 Integration was off the first page. The rig filters the list to the module (`tests/rig.js`). Test code
   only; the module is unaffected.

## Not checked on 2027

- Vision button and window scripts, and a Vision user without an author role (on 8.3 too; `docs/TESTING.md`).
- Trusting the signed 2027 file by hand, through Quarantined Modules: the rig writes `certFingerprint` into `modules.json`
  instead (`docs/modules-cloud-signing-and-2027-install.md` in the workspace says how to do it by hand).
- ARM, Windows, and any 2027 beta after beta5. The findings here were made on beta4; the 5.0.2 code has since passed the 2027
  suites and the refusal check on beta5 (`docs/TESTING.md`). The final 2027 release may need a rebuild.
