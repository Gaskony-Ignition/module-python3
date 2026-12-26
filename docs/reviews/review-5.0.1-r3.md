# Review r3: Python 3 module 5.0.1, 045dd8e..135c70d

This is the third independent review of `cloud/python3-5.0.1`. It covers the commits made after review r2 (at 045dd8e) up to
135c70d. The reviewer wrote none of these commits:

- 4c0393e: the fix for B1. It adds `common/.../PythonNumbers.java`, which the gateway and the client scope share, plus
  `ClientFunctionsJsonTest`, `SCRIPT_FUNCTIONS.md` and the CHANGELOG. It was written by the r2 reviewer.
- b32a968: the crop fix in `tests/designer-screenshots.js`.
- 135c70d: the two Designer pictures, retaken, and the tree caption.

Read first: the repo `CLAUDE.md`, `docs/TESTING.md`, and r2 (`docs/reviews/review-5.0.1-r2.md` on `cloud/review-python3-5.0.1-r2`).

The reviewer pushed three commits on top. Each is described below. The final head is **62b75f7**:

- 557c0ba `fix(tests)`: the Designer and Vision suites compile their helpers as UTF-8 (finding R2).
- 3c0429d `test`: the Designer, Vision and Perspective checks now tell an int from a float (finding R1).
- 62b75f7 `docs`: the project tree caption, and `SCRIPT_FUNCTIONS.md` (r2's N4).

## Verdict: PASS

There was one blocking finding (R1): no automated test checked what the Designer or Vision scope gets for an int. The suites
could run in this sandbox, so the reviewer added the checks to them and confirmed that they fail when the fix is removed. With
that done, nothing is left open that blocks. The fix in 4c0393e is the smallest change that removes the cause, and it holds up
across all the cases below.

## Blocking

**R1. Fixed in 3c0429d: no live test checked that the Designer and Vision scopes get an int back as an int.** At 135c70d:

- `tests/vision.js:33` read every result with `Number(JSON.parse(s))`, so `'42'` and `'42.0'` both passed.
- `tests/designer.js:797` matched `/\n42(\.0)? 42(\.0)? 42\.0 42(\.0)?\n/`, which also accepts both.
- The Perspective (gateway scope) checks in `tests/suites/project-scripts.test.js:13,18,24,28-39` did the same.

So B1 (r2) had a unit test, `ClientFunctionsJsonTest`, but nothing that ran in a real Designer or Vision client.

The fix makes each check compare exactly what the script wrote:

- Vision and Perspective expect `'42'`, `'10'`, `'2'` and `'3'`/`'15'` for the timer and tag scripts, and `'42.0'` for `math.sqrt`.
- The Designer expects the Console line `42 42 42.0 42`.
- `docs/TESTING.md` says so.

**Break-check (real Vision client and Designer, this sandbox).** The reviewer built a module with `getAsDouble()` back in
`Python3ClientFunctions.fromJson`:

- `node tests/vision.js` failed 1 of 3 (`expected: '42'`, `actual: '42.0'`, exit 1).
- The Designer's "Ignition Script Console" test failed: the Console printed `42.0 42.0 42.0 42.0` (exit 1).
- On the real build both pass.

The Perspective tightening was not break-checked on its own. The gateway half of the int fix (8be852f) is already caught by
`BridgeNumberTypesTest` and `rest.test.js`, so the reviewer did not build a gateway-broken module.

## Not blocking

- **R2. Fixed in 557c0ba: the Designer and Vision suites could not start on a host with no UTF-8 locale.**
  - The cause: `tests/designer.js:162` ran `javac` with no `-encoding`. `Probe.java` has box-drawing characters in its comments
    (`:144`), so javac in the POSIX locale stopped with "unmappable character". Every Designer and Vision test then failed in its
    `before` hook (seen here: Vision 0 of 3).
  - The fix: both `javac` calls (the probe and `tests/vision.js:143` VisionRpc) pass `-encoding UTF-8`. This is the same
    cause as 2239a10, in the test harness. The CHANGELOG notes it under the UTF-8 build entry.
  - Without the fix the suite fails here (exit 1, 3 failed in the hook). With it, 3 of 3 pass.
- **R3. The project tree caption claimed what the picture does not show** (`README.md:51-52`, fixed in 62b75f7). The retaken
  picture shows Python 3 Scripts, Reports (weekly_rollup, daily_summary), Fixture and Demos (word_count, ProductionStats,
  fizzbuzz, hello_pool), all rows whole. The caption still said "alongside built-in nodes such as Scripting and Sequential
  Function Charts", and those nodes are out of the frame. It now says they sit above it, out of this view. The alt text was
  already right.
- **R4. The tools menu picture passes.** It shows the whole menu: Python 3 Script Console v5.0.1 at the top, Console through
  Keyboard Layouts, then Launch Project, down to its bottom border. The window around the menu (title bar, a heading, a text
  field) is cut at the right and bottom edges. That reads as background, not as a fault.
- **R5. A Live run hung after a dialog handler failed, and the error never reached the log**
  (`tests/suites/web-scripts.test.js:69-83` and `web-ui.test.js:230-245`).
  - In the first full run, "Save over a script someone else changed... OK after a delete" and the IDE's "Overwrite after a
    refusal..." each timed out on "the confirm, then the refusal". Each file then hit its 600 s timeout: 6 failed, and the run
    exited 1.
  - `watcherSawDelete` runs inside the page's `dialog` handler. If it throws (a non-200 from `scripts/list`, or 30 s without
    the watcher seeing the delete), the dialog is never accepted and the error is lost. The page stays blocked, and every later
    test in the file times out on `page.goto`.
  - The two files alone then passed 43 of 43, and a second full run passed 96 of 96. So this is intermittent, and its cause
    was not seen.
  - Suggested fix: catch the error in the handler, accept the dialog anyway, and fail the test with the error that was caught.
    It is not blocking because it is not caused by these commits, but a release run can trip on it.
- **R6. NaN and Infinity come back as the strings `'NaN'`, `'Infinity'` and `'-Infinity'` in every scope.** Gson reads the
  bridge's unquoted NaN as a string, and so does the client. The behaviour is consistent and has not changed from 5.0.0, but
  `docs/SCRIPT_FUNCTIONS.md:8` ("a float as a float") does not mention it.
- **R7. Nit: `Python3Executor.toJavaNumber`** (`gateway/.../Python3Executor.java:52`) is now a one-line wrapper round
  `PythonNumbers.toJavaNumber`. It is kept for `PYTHON_NUMBERS` and the existing tests. That is harmless, and inlining it
  would be a slightly smaller change.
- r2's N1-N3, N5 and N6 still stand, unchanged. N4 is fixed in 62b75f7. N7 is now R8:
- **R8.** `test-gate.sh` reports Designer, Live and Vision as not passed for 62b75f7. This is expected before the signed
  release run.

## 4c0393e, checked

| Check | Result |
| --- | --- |
| Smallest change for the cause | Yes. The only lossy line was `Python3ClientFunctions.fromJson`'s `p.getAsDouble()`. The fix moves the gateway's existing rule, unchanged, to `common` and calls it from both sides. Nothing else changed in behaviour. |
| One class in both scopes | Yes. `PythonNumbers` is in `:common` (scope `GCD`, `build.gradle.kts:46`). `Python3Executor.toJavaNumber:52` and `Python3ClientFunctions.fromJson:134` are its only callers (grep). |
| Integer, Long and BigInteger boundaries | Probe on the compiled classes: 2147483647 and -2147483648 give Integer; 2147483648 and -2147483649 give Long; 9223372036854775807 and -9223372036854775808 give Long; 9223372036854775808 gives BigInteger. |
| -0 | Python's int has no -0. The text `-0` gives Integer 0. The float `-0.0` gives Double -0.0 on both sides. |
| Floats | `3.0` gives Double 3.0, and Python writes it with the point. `1e+20` (Python's form) gives Double 1.0E20. The RPC re-encodes it as `1.0E20`, and the client still reads a Double. `1.5e-07` gives Double. |
| NaN and Infinity | The bridge can send them (`json.dumps` uses `allow_nan` by default). The gateway reads them as strings, the RPC sends `"NaN"`, and the client gets the string. Same in every scope (R6). |
| Booleans and None | Boolean and null on both sides. Unit-tested in the new test. |
| Nested lists and dicts | `[[1,[2.0,{"k":[3]}]],true,null]` gives Integer, Double, Integer, Boolean, null on both the gateway reader and the client. |
| Docs and CHANGELOG | They say what a Jython caller now gets: int as int (long when larger), float as float, in gateway, Designer and Vision alike, and `30 / 7` is `4` (write `30 / 7.0`). This is accurate. Jython 2.7 maps Integer to `int`, and Long or BigInteger to `long`. |
| Break-check of the unit test | With `getAsDouble()` back: `ClientFunctionsJsonTest` failed 2 of 3 (the new test and the callScript test, which expects `1`), exit 1. Restored: it passes. |

## Runs (reviewer, this sandbox, unsigned builds)

| Run | Result |
| --- | --- |
| `./gradlew --no-daemon test --rerun-tasks`, JDK 17, `LANG`/`LC_ALL` unset, at 135c70d (no Java change after it) | exit 0. 641 tests, 0 failed, 0 skipped. 0 `unmappable` lines. |
| `cd web-ui && npm test` | exit 0. 53 passed (11 files). |
| Live: `PY3_RIG_PROXY=$HTTPS_PROXY PY3_RIG_CA=/root/.ccr/ca-bundle.crt node tests/run.js`, 8.3.10, `ciopfs` and `/dev/fuse` present, run 1 | exit 1. Main suite: 61 passed and 6 failed of the 69 it reported, because two files hit their timeout. Offline 3 of 3 and download 2 of 2 passed. See R5. |
| Live, the same command with `TEST_FILE=web-scripts.test.js,web-ui.test.js` | exit 0. 43 passed. |
| Live, the same command, run 2, with the tightened Perspective checks | **exit 0. 96 passed (main 91, offline 3, download 2), 0 skipped.** |
| Vision: `PY3_RIG_PROXY=… PY3_RIG_CA=… node tests/vision.js`, at the final test code | exit 0. 3 passed. Results `"Exec":"42"`, `"CallModule":"42.0"`. |
| Vision, the same, on the `getAsDouble()` build | exit 1. 1 failed (`expected '42'`, `actual '42.0'`). |
| Designer: `PY3_RIG_PROXY=… PY3_RIG_CA=… node tests/designer.js`, at the final test code | exit 0. 21 passed. |
| Designer "Ignition Script Console" only, on the `getAsDouble()` build | exit 1 (`42.0 42.0 42.0 42.0`). |
| `git fetch --tags`, then `bash workspace-ignition/modules/readme-gate.sh .` (workspace 802f2f1) | exit 0 at 135c70d and at 62b75f7. |
| `workspace-ignition/modules/test-gate.sh .` | exit 1. Only "has not passed for …" lines (Designer, Live, Vision). |
| `tests/designer-screenshots.js` | Not rerun. The pictures in 135c70d were judged by eye (R3, R4). |

Notes on the sandbox:

- Gradle used a local `~/.gradle/init.d` mirror for Maven Central, because of 429s. It was not committed.
- Playwright `chromium-1260` was linked to the 1243 build.
- The Designer and Vision suites need `PY3_RIG_PROXY`/`PY3_RIG_CA` here, as Live does. Without them the gateway's Python
  download fails on the proxy's certificate.
