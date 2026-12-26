# Review r2: Python 3 module 5.0.1, 3a76597..045dd8e

This is an independent second review of `cloud/python3-5.0.1`, covering the commits after the first review (at 3a76597) up to
045dd8e. The reviewer wrote none of those commits. Read first: the repo `CLAUDE.md`, `docs/TESTING.md`, and the first review
(`docs/reviews/review-5.0.1.md` on `cloud/review-python3-5.0.1`). The commits covered are the UTF-8 build (2239a10),
Diagnostics fitting 1366x640 (ca8d418), autocomplete showing whole names (cf5e0fb), ints staying ints and results shown as JSON
(8be852f, 5d7f8d8), the Dashboard's four cards on one row (278f735), the Designer Diagnostics Level column (229f00c), audit line
breaks (173ed87), every page fitting and the Scripts Refresh button (63c6fd5), docs, and the retaken pictures.

The reviewer pushed two commits on top, both described below: 4c0393e (B1) and b32a968 (the crop for B2). The final head is
b32a968.

## Verdict: FAIL

There are two blocking findings. The reviewer fixed B1 in code. B2 needs two Designer pictures retaken. The fix to their crop is
committed, but this sandbox has no Designer or X tools (no xdotool, wmctrl, xclip or openbox), so the reviewer left the pictures
as they are. The BUILD phase (part 2) was not run, because the brief runs it only on a PASS with no picture to retake.

The fixes themselves are sound. Each one goes after the real cause, and every test that was added fails when its fix is removed
(see the break-checks below).

## Blocking

**B1. Fixed in 4c0393e, needs an independent look and the Vision suite: in the Designer and Vision scopes, ints still came back as
Double.** 8be852f fixed the gateway's reader (`Python3Executor`'s `ToNumberStrategy`) but not the client side. At 045dd8e,
`common/src/main/java/com/gaskony/python3/Python3ClientFunctions.java:134` read every RPC number with `p.getAsDouble()`. As a
result, `system.python3.exec("result = {'days': 30}")` in the Designer Script Console or a Vision client still gave `days=30.0`,
while the same call in gateway scope gave 30. The class's Javadoc ("Numbers come back as Double, as they do from a gateway-scope
call", `:123`) was no longer true. `ClientFunctionsJsonTest:30` still asserted `1.0`. Meanwhile the CHANGELOG says the fix covers
Jython callers.

The gateway side of `scriptingCall` was already correct: `Python3RpcHandler.toJson` writes an Integer as `30` and a Double as
`30.0`, so the RPC message keeps each number's kind. Only the reading end lost it.

The fix in 4c0393e moves the int rule to `common/.../PythonNumbers.java`. `Python3Executor.toJavaNumber` and
`Python3ClientFunctions.fromJson` now both use it. A new test, `ClientFunctionsJsonTest.numbersComeBackOfTheSameKindAsInAGatewayScopeCall`,
checks Integer, a negative, Long, BigInteger, a whole Double, a fraction, a boolean and null. Break-check: putting `getAsDouble()`
back makes it fail, along with the existing callScript test, which now expects `1`. The fix also updates
`docs/SCRIPT_FUNCTIONS.md:8`, which said "Numbers come back as floats (`42.0`)", and the CHANGELOG. Both now say that every
scope gets ints, and that Jython's `/` on two ints divides whole (`30 / 7` is `4`, where 5.0.0 gave 4.29). That is a behaviour
change existing scripts can notice.

**B2. Two Designer pictures cut a row, which a reader would take for a fault.** The reviewer looked at all 9 pictures. The capture
agent reported four that cut something mid-row; here is the decision for each:

| Picture | Decision |
| --- | --- |
| `designer-project-browser-tree.png` | **Fault.** fizzbuzz is cut in half by the Project Browser panel's bottom edge, the fourth Demos script (hello_pool) is hidden below it, and strips of the Tag Browser show under the tree. The caption lists the Demos folder as "(word_count, ProductionStats, fizzbuzz)", which reads as the whole folder. The crop (`tests/designer-screenshots.js:72` at 045dd8e) ran 85 px past the root to the last row's centre, whether or not the panel showed it. |
| `designer-tools-menu.png` | **Fault, minor.** The crop stops at a fixed `item.y + 8 * item.h` (`:62`), which goes through the menu: the bottom edge of Keyboard Layouts sits on the crop line and the rest of the menu is missing, so the menu looks cut off rather than ending there. |
| `designer-script-editor.png` (line 7) | **Not a fault.** Line 7 is longer than the editor pane and runs under the split divider, as any editor shows a long line. The web IDE picture does the same at line 8. |
| `designer-diagnostics.png` (last log row) | **Not a fault.** The log is a scrolling table with its scroll bar showing. A part row at the bottom of a scrolling list is how the dialog looks to a user, and the dialog itself is whole (window frame included). |

The crop fix is in b32a968 and has not been run yet:

- **Tools menu:** the crop now ends at the bottom of the menu's last item plus its border, so the picture shows the whole menu.
- **Project tree:** the tree is scrolled one wheel step at a time until the last row under Python 3 Scripts is wholly inside the
  panel's visible area. The crop then runs from a whole row two above the root to the bottom of that last row. The script stops
  with an error if no scroll position shows the rows whole.

**How to retake:** on a machine with the Designer suite's requirements (Docker, Node 22, JDK 17+, Xvfb, xdotool, xclip, wmctrl,
openbox), run `./gradlew assemble && node tests/designer-screenshots.js`. It rewrites all five `docs/images/designer-*.png`; commit
only `designer-tools-menu.png` and `designer-project-browser-tree.png`, after checking them by eye. Then update the README caption of
the project tree to list the Demos scripts the new picture shows (hello_pool among them). If the tools menu turns out taller than
the Designer window, crop to the end of the built-in tools section instead.

The README gate passes either way: all 9 pictures are newer than the UI changes.

## Not blocking

- **N1. The audit escape covers `\`, LF and CR only** (`gateway/.../Python3RestEndpoints.java:493-504`). Other line terminators
  pass through unchanged: U+2028/U+2029, NEL (U+0085), VT and FF. Logback and `BufferedReader` do not split on them, so they
  cannot forge a line in the log file. A browser `<pre>` may still draw U+2028 as a line break. Tabs pass through unchanged,
  which is right: they are not line breaks. The escape runs before the 200-character cut, so a cut can fall between the two
  characters of an escape (`…\` then `... (truncated)`). That is cosmetic.
- **N2. Old records and new records show CR differently in the Designer.** `DiagnosticsPanel.oneLine`
  (`designer/.../DiagnosticsPanel.java:395`) draws CR LF, CR and LF all as `\n`. The gateway writes CR as `\r`. So an older
  CRLF record shows `a\nb`, while a new one shows `a\r\nb`. In an older record, a literal backslash-n in the code also looks the
  same as a line break, which cannot be fixed now. Both are cosmetic.
- **N3. `DiagnosticsLogColumnsTest.levelColumnFitsTheLongestLevelAndItsHeaderInTheDialogsFont` passes with the old 45/55 px
  widths.** At 11 pt the old widths happened to fit, so only the 2x-scaling test (`levelColumnRefitsWhenTheDesignerScalesTheFonts`)
  catches the regression. That still covers the bug the picture showed, which was at 2x.
- **N4. `docs/SCRIPT_FUNCTIONS.md:4-5` says the Designer and Vision scopes "have not yet been run against a real Designer or
  Vision client".** The Vision suite does exactly that (`tests/vision.js`, `TESTING.md` Vision row), so the sentence is out of date. Left as is.
- **N5. Nit: the web pictures show US dates and 12-hour times** (`script-library.png`: "Last modified: 12/26/2026, 10:16:44 AM";
  the Dashboard: "10:16:50 AM"). The page formats dates with the browser's locale, and Playwright defaults to en-US. The workspace
  uses DD/MM/YYYY and 24-hour time. `tests/screenshots.js` could open its page with `locale: 'en-AU'`. This was already the case
  before these commits.
- **N6. Nit: `web-ui/src/components/DashboardView.tsx:273`.** A leftover `{/* Quick Actions */}` comment is separated from the
  block it names by a blank line.
- **N7. `test-gate.sh` reports Designer, Live and Vision as not passed for HEAD.** This is expected before the signed release
  run, which the brief records with `test-mark.sh`. B1 changes `Python3ClientFunctions`, which only the Vision suite and
  `ClientFunctionsJsonTest` exercise. The Vision suite must pass on the signed 5.0.1 file before release.

## What was checked, fix by fix

| Fix | Real cause, smallest change | Cases around it | Test that fails without it |
| --- | --- | --- | --- |
| UTF-8 build (2239a10) | Yes: no `options.encoding` was set; `javac` and `javadoc` now use UTF-8 in every subproject | Javadoc included | `SourceEncodingTest` (2 tests) fails with the line removed; that build printed 406 `unmappable` warnings, and the real builds 0 |
| Diagnostics fits (ca8d418) | The panels are side by side and Raw Diagnostics opens in a `Modal`. This is a layout change, kept as small as the page allows | Dialog closes with the Close button and with Escape (live test) | The live "Diagnostics shows every metric card" test, and the page-scroll sweep |
| Autocomplete whole names (cf5e0fb) | Yes: the list used Jedi's `complete` (the rest of the word) where it needed `name`, and the word start crossed the dot | Inserting replaces only the part after the dot; list width clamped 260-560; the description wraps with no fixed width | `CompletionPopupTest` (2 tests fail when `complete` is put back) |
| Ints stay ints (8be852f, 5d7f8d8) | Yes on the gateway (`setObjectToNumberStrategy`), but the client path was missed (B1) | Integer/Long/BigInteger limits are correct (`bitLength() < 32` keeps `Integer.MIN_VALUE`); bool stays Boolean; None stays null; nested lists and dicts are read by the same adapter; NaN and Infinity arrive as the strings they were before (Gson reads them unquoted), so nothing changed there | `BridgeNumberTypesTest` (3), `Python3IntegrationTest` (6), live `rest.test.js` exact `'42'` and the dict JSON |
| Dashboard one row (278f735) | Yes: a 4-column grid with capped columns; while Python is not ready the Dashboard does not repeat the app-wide banner | Narrower than 1100 px it shows 2 x 2 | Live "Dashboard shows its four cards on one row" and the Dashboard sweep |
| Level column (229f00c) | Yes: column width measured from the renderers and refitted when the font changes | 2x font scaling | `DiagnosticsLogColumnsTest` 2x test (see N3) |
| Audit line breaks (173ed87) | Yes: escaped at the one place the details are written; the Designer draws older records' breaks | Backslash, CR, LF, old records; see N1 and N2 for the rest | `Python3RestEndpointsUtilTest` (2), live "Audit log: a two-line script keeps its line break visible" |
| Every page fits, Scripts Refresh (63c6fd5) | Yes: `min-width: 0` on the filter box and its input; the sweep now also finds content clipped by a panel that hides its overflow, and a page that is left out of the sweep | Every sidebar page | Live "Scripts has no page scroll…" (`clipped: .script-tree-refresh`), "the fit checks cover every view" |

The docs, CHANGELOG 5.0.1, `TESTING.md` rows and counts, and `CODE_COVERAGE.md` match the code (counts updated by 4c0393e: Unit 641).

## Runs (reviewer, this sandbox, unsigned)

| Run | Result |
| --- | --- |
| `./gradlew --no-daemon test --rerun-tasks`, JDK 17.0.21, `LANG`/`LC_ALL` unset, at 045dd8e | exit 0; 640 tests, 0 failed, 0 skipped; 0 `unmappable` lines |
| `./gradlew --no-daemon check --rerun-tasks` with 4c0393e | exit 0; 641 tests (607 gateway, 34 designer), 0 failed; Checkstyle and SpotBugs pass; 0 `unmappable` |
| `cd web-ui && npm test` | exit 0; 53 passed (11 files) |
| `PY3_RIG_PROXY=$HTTPS_PROXY PY3_RIG_CA=/root/.ccr/ca-bundle.crt node tests/run.js`, 8.3.10, at 045dd8e | exit 0; 96 passed (main 91, offline 3, download 2), 0 skipped; `ciopfs` and `/dev/fuse` were present, so the case-fold test ran |
| `bash workspace-ignition/modules/readme-gate.sh .` after `git fetch --tags` (workspace 610c7db, gate unchanged on 802f2f1) | exit 0, compared with v5.0.0 |
| `workspace-ignition/modules/test-gate.sh .` | exit 1, only "has not passed for 4c0393e7d153" lines (Designer, Live, Vision) |
| Designer and Vision suites, `tests/designer-screenshots.js` | not run: no Designer or X tools here |

### Break-checks (scratch worktree, never committed)

| Break | Result |
| --- | --- |
| Unit, one build with all seven fixes broken: number strategy removed, `escapeLineBreaks` call removed, `displayText` back to `toString()`, Level column back to 45/55 px with no refit, `oneLine` renderer removed, completions back to `complete`, `options.encoding` removed from `JavaCompile` | exit 1. Failed: `BridgeNumberTypesTest` 3/3, `Python3IntegrationTest` 6, `Python3RestEndpointsUtilTest` 2 (audit), `CompletionPopupTest` 2, `DiagnosticsLogColumnsTest` 2, `SourceEncodingTest` 2; 406 `unmappable` lines |
| Unit: `Python3ClientFunctions` back to `getAsDouble()` (B1) | exit 1: `ClientFunctionsJsonTest` 2 of 3 fail |
| Live, `TEST_FILE=rest.test.js,web-ui.test.js,web-pages.test.js`: Dashboard grid back to `auto-fill, minmax(240px, 1fr)`, Scripts `min-width: 0` removed, audit escape removed, number strategy removed | exit 1, 61 passed, 6 failed: POST /exec (ints), the audit line break, the Dashboard sweep, the Scripts sweep (`clipped: .script-tree-refresh … by .script-tree-panel`), Dashboard four cards on one row, the sidebar fit |

## Before release

1. An independent look at 4c0393e and b32a968.
2. Retake the two Designer pictures (B2) and update the project-tree caption.
3. Run the signed release suites (Live, Designer, Vision) through `test-mark.sh`.
4. Run the README gate and the BUILD phase on the new tip.
