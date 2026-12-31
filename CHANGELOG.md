# Changelog

All notable changes to the Python 3 Integration module for Ignition 8.3+.

**Format:** Based on [Keep a Changelog](https://keepachangelog.com/)
**Versioning:** [Semantic Versioning](https://semver.org/)

---

## [Unreleased]
### Security
- Web UI build tooling: `minimatch` 11.0.12 to 11.0.31 in `web-ui/package-lock.json` (GHSA-p9q2-3w37-w9wr), with the two
  dependencies it now requires newer (`brace-expansion`, `@isaacs/nonrecursive-glob-match`). Development only; the built
  web page is byte-identical.
- Web UI build tooling: `rimraf` 6.1.4 to 6.1.7 and `glob` 14.0.6 to 15.0.20 (GHSA-c2rc-mfgr-7g6v, GHSA-hp5p-9wvv-f553,
  GHSA-ph72-6qx5-m2gq, GHSA-w4g8-mp59-hhc3). Development only; lockfile change.

### Fixed
- Unit test only: the read-only-folder save test can now fail when the tests run as root.

### Changed
- README and testing guide: the Ignition 2027 suite commands use 2027.2.0-beta5, on which the 5.0.2 code passed them.
  First steps and the Ignition 2027 notes say the same.

## [5.0.2] - 29/12/2026
### Fixed
- **A failed save says what happened to each file (GAS-639).** A file the save could not open was reported as "left as
  written". A file the save could not read or open is now said to be never written, and no undo of it is attempted; a new
  script's file is said to be removed again, an existing one's put back. When an undo does fail, each file is given as left as
  written, as it was before, or in an unknown state.
- **A refused case-only rename gives the old spellings back.** When a write failed after `report` had been renamed to
  `Report` (or its folder's case changed), the old content came back under the new name. The names are now renamed back too.
  Where one cannot be, the error says which; two folders that the change of case merged into one stay merged, and the error
  says so.
- **Code completion no longer stops working after a damaged cache file.** All the Python processes shared one cache, so one
  could read a file another had only half written, and a half-written file then failed every completion that needed it
  (`EOFError: Ran out of input`). Cache files are now written whole or not at all, each process has its own cache folder in the
  module's data folder, which the process replacing it takes over, and a damaged file is removed and written again.
- **A Python is no longer given compiled wheels it cannot load.** The bundled compiled wheels are for CPython 3.11 on
  x86-64 Windows and Linux. Each installed Python is now asked what it is, takes the bundled wheels whose Python, ABI and
  platform tags match (any version takes the pure Python ones) and the rest from PyPI. So **any other Python version or
  build, ARM and macOS need internet for a bundle with compiled wheels** (web, data science), as data science on Linux
  already did. Online, pip may also take a newer version of a package than the bundled one.
- **A bundle no longer downgrades what one of its own packages needs, or upgrades what is already installed.** Bundled and
  PyPI packages are resolved in one pip run. `pip check` runs before and after: a new conflict fails the install with its
  output, and one already there is a warning.
- **A pip that hangs is now stopped at its time limit.** The limit is 600 seconds for each install, uninstall and check;
  `-Dignition.python3.pip.timeout.seconds=<seconds>` in `ignition.conf` changes it.
- **A bundle that fails to install says what happened on each Python.** A second Python it could not be installed into is
  named. Packages left installed by a failed `pip check` are listed, and uninstalling the bundle removes them from the list.
- **Deleting a script succeeds once its `.py` is gone.** A folder that could not be tidied up afterwards reported the delete
  as failed and left the script listed. It is now a warning in the log; a sidecar file that could not be removed is named.
- **A case-only rename of a script now renames its files on Windows.**
- **A case-only rename that cannot be fully undone names the file as it was left**, and an unexpected error in the undo no
  longer stops the other names being renamed back.
- **Stopping the module during Python start-up is not logged as a failure.**
- **A move is never undone once the old copy is gone.** An unexpected error while tidying up the old folder says the script
  was moved. A save that fails with an unexpected error and cannot be undone says which files are left.
- **Code completion with another version of parso** uses parso's own cache handling instead of failing every completion,
  and a decoding error that does not come from the cache no longer clears it.
- **The package catalogue names the wheels that are bundled.** Its wheel lists gave older versions (jedi 0.19.2 and parso
  0.8.5 for the bundled 0.20.1 and 0.8.7, and the same in the web and data science bundles). Each bundle's size is now that
  of the wheels carried for the gateway's platform, read from the files.
- **Saving through a broken link is refused.** A script file that is a link to a missing file was written through, which
  made the target; a failed save then removed the link and left that file. The save now says to repair or remove the link.

### Known limits
- **If the gateway JVM is killed while a script is being saved, that script's content can be lost**, the same as in 5.0.1.
  A save writes the file in place.

### Changed
- **Test suites only: `Designer2027` and `Vision2027` (GAS-639).** The Designer and Vision client suites now build their
  client container from the gateway image under test, and `docs/TESTING.md` lists both on 2027.2.0-beta4 with the signed
  2027 file, so the release gate asks for them. The inventory's count is corrected.
- **Test suites only: live tests for the scripts folder (GAS-639).** Links, swaps, replacements and the legacy `index.json`
  migration, which only unit tests covered, now have live tests too. `Live2027` is named on every `Live` row, so
  the release gate requires it. Unreadable folders, failed saves and moves that cannot clear the
  old copy have live tests too. Two saves at once, and a save against the folder swap, are listed as properties
  proved by unit tests, and the two-saves tests force the collision every time. So is a folder inside the tree
  changed by something else while a save is writing. The inventory has 186 actions, all with a live test named.

## [5.0.1] - 25/12/2026
### Added
- **A file for the Ignition 2027 beta (GAS-470).** The same code builds two files: `./gradlew build` makes
  `Python3-<version>.modl` for Ignition 8.3 (required version 8.3.0, unchanged) and `./gradlew build -Ptarget2027` makes
  `Python3-<version>-ignition2027.modl` for Ignition 2027 (required version 2027.2.0). A gateway refuses the other version's
  file. Ignition 2027 is a beta (pre-release) from Inductive Automation: the 2027 file is tested on 2027.2.0-beta4 only, and the
  Designer has not been run on it. The live suite runs on 2027.2.0-beta4 with the 2027 file (`Live2027` in `docs/TESTING.md`);
  `tests/refusal.js` checks each gateway refuses the other file. Findings: `docs/IGNITION-2027.md`.

### Fixed
- **The script watcher keeps watching when a folder is removed while it rescans.** A folder that disappeared part-way through
  the rescan that follows a change (the module's own delete removes a folder it leaves empty; a person may `rm -rf` one) made
  `Files.walk` throw an `UncheckedIOException`, which escaped the scan's `catch (IOException)` and ended the
  `python3-scripts-watcher` thread: no edit, create or delete made outside the module was seen again until the module
  restarted, and a save rescanning at that moment failed. The scan and the folder registration now skip what vanished, an event
  overflow triggers a rescan instead of being ignored, and a failed pass is logged instead of ending the thread.
  `ScriptWatcherChurnTest` removes folders while the watcher and saves rescan, then checks a dropped-in script and its delete
  are still seen. This was the intermittent Live failure in `web-scripts` and `web-ui`: on a loaded host the permissions suite's
  delete of `Perm/perm_author` landed in the rescan its save had started, the thread died, and the tests that wait for an
  out-of-band delete while a confirm is open then held the page until the file timed out.
- **A folder the gateway cannot read no longer hides every saved script.** The rescan stopped at the first folder or file it
  could not read (another user's copy, a wrong `chmod`) and published what it had, an empty list: every script vanished from the
  list and from `callScript` until the folder was fixed. An unreadable folder or file is now warned about and skipped like an
  unreadable script, the rest of the tree is still scanned, and a scan that fails (the scripts folder itself cannot be read)
  keeps the scripts already loaded. `ScriptScanUnreadableTest`: as an ordinary user it takes the permission away for real, and
  as root (which reads every folder) it fails the same path through a test seam, so no test is skipped in either run.
- **The script watcher starts, and keeps watching the rest of the tree, with an unreadable folder in it.** The folder
  registration rethrew what the scan now skips: with one folder the gateway cannot read in the tree at startup the watcher did
  not start ("Could not start script filesystem watcher"), so no out-of-band create, edit or delete was seen until a restart, and
  in a rescan it stopped part-way and left the folders after that one unwatched. Such a folder is now warned about and skipped,
  and the rest of the tree is watched. `ScriptScanUnreadableTest`.
- **A folder that leaves the tree is no longer watched.** A folder moved out of the scripts tree, or the scripts folder moved
  away, kept its watch: its changes rescanned the real tree for nothing, and its watches counted against the system's inotify
  limit until it was deleted. A rescan now cancels every watch key that no longer names a folder of the tree, including the
  old key of a folder replaced by a new one of the same name. `ScriptWatcherMoveTest`.
- **A watcher pass that fails no longer leaves its folder unwatched, and says where it failed.** An exception part-way
  through one batch of events skipped the reset of that folder's watch key, so the folder was never reported again; the reset now
  always runs, and the "Script watcher pass failed" warning carries the stack trace. `ScriptWatcherPassTest` also covers a folder
  with more changes than its watch key holds (an `OVERFLOW`), which is rescanned.
- **A folder moved out of the scripts tree takes its scripts with it.** Only a script or meta file, or a new folder, counted
  as a change, and a folder moved away (`mv Scripts/X /elsewhere`) reports one delete for the folder and nothing for the files in
  it: its scripts stayed listed and callable until something else caused a rescan. Any change in the tree now rescans it.
  `ScriptWatcherMoveTest`.
- **A folder made inside a renamed folder is watched.** After `RenA` was renamed to `RenB` in the tree, the JDK kept the
  folder's old watch key, which still named `RenA`, so a subfolder made in `RenB` looked like it was not there and was never
  watched: scripts dropped into it were not seen. Every rescan now registers every folder again, without asking which path the
  event named. `ScriptWatcherMoveTest`.
- **A delete no longer races a save into the same folder.** A delete that empties a folder removes it, and it did so outside
  the lock a save holds: a save into that folder at the same moment could fail (`NoSuchFileException`), or the delete reported a
  `DirectoryNotEmptyException` after its files were already gone. A delete now takes the same lock. `ScriptWatcherChurnTest`.
- **A scripts folder removed and made again is watched again.** Nothing inside the tree reports the scripts folder itself
  being made, so after `scripts/` was removed and made again the watcher saw nothing until the module restarted. Its parent is now
  watched for that one name, and the new folder is registered and rescanned. `ScriptWatcherMoveTest`.
- **A scripts folder that is a symbolic link is listed and watched.** When `data/python3-integration/scripts` was itself a
  link to a folder (scripts kept on another disk), the walk, which does not follow links, visited it as a file: no script was
  listed at start, none added later was seen, and a save into it went unlisted (5.0.0 behaved the same; a link higher up the
  path was fine). The scan, the watcher and the tree checks now work from the folder's real path, found again at every rescan
  and at the start of every save, delete and reload, so a scripts folder removed and made again as a link, or replaced by a link
  while the gateway runs, is followed too. `ScriptsFolderLinkTest` (at start, a script added later, a save, replaced by a link
  while running, made again as a link).
- **A linked scripts folder is followed when its target is replaced.** With `scripts -> T`, removing `T` dropped its scripts
  (correct), but when `T` was made again nothing reported it: only the link's own parent was watched. Its scripts were not listed
  or watched until a restart, and a save wrote into `T` and reported success but stayed unlisted. The same held when `T`'s parent
  was removed and made again too, when a link in the middle of the target's path (`scripts -> mnt/T`, `mnt` a link) was
  re-pointed, and when `T` was swapped for another folder by two renames (`mv T T.old; mv T.new T`). Rather than a watch for each
  shape of link chain, the watcher checks every 2 s whether the scripts path's real path, the root folder's file key (inode), or
  why it does not lead to a folder has changed, and rescans and watches the new tree when it has; an idle check costs one
  `toRealPath` and one stat. The check runs on a deadline, so steady events beside the scripts folder (`default-python.txt`
  written in its parent) do not put it off. The root folder removed (its watch is invalidated) also starts a pass, which covers
  an empty target removed and made again at once, often with the same inode. The scripts path's own parent is still watched, so
  a change there is seen at once. A save never makes the root folder itself again, except a plain (not linked) scripts folder:
  a save landing between a swap's two renames used to make a new, empty `T` and write into it, so the deploy's second rename
  failed or nested; it is now refused ("Nothing was saved: … was moved or removed while saving"). The root going later in the
  save is refused the same way. On Linux both files are written through one open handle on the folder, so they land together
  wherever it is, and if afterwards it is not the folder at that path under the root (its file key), or the script is not
  listed, both are put back as they were (removed, or their old content) before the refusal: no split, half-written or unlisted
  save is reported as saved, and no script file is left written, apart from one instant after the save's last check (see
  `docs/KNOWN_ISSUES.md`); a folder the save had just made may stay, empty, in the folder moved away. A move removes its old
  copy through a handle on that folder too, only while the folder written is still in place, and a refusal after the move says
  so ("The script was moved from …, but the scripts folder … changed while saving"). Once the old copy's script is removed the
  new copy is never undone: a sidecar that cannot be removed is reported ("The script was moved from …, but the old copy's … could
  not be removed"), and an old folder that cannot be removed is logged. A move whose old folder was removed out of band is
  refused as that ("the script to move, '…', is no longer there"). Where the JDK has no such handle (Windows, macOS) the files
  are written by path: a folder swapped in is not written into after the check before each write, and a refused save is
  undone by path while the folder there is still the one written; once it is not, its files are left where they were written,
  and the caller is told which and where ("… could not be put back: … left as written in the folder that was at …"). A folder is
  told from another by its file key, or on Windows, which has none, by its creation time: two folders made within the same
  tick of the file system's clock cannot be told apart there. NTFS tunnelling does not give a folder swapped in the old
  folder's creation time: measured on Windows 11 Pro, NTFS, on 28/12/2026, folders do not tunnel (files do, and the key reads
  only a folder); other file systems, such as FAT or an SMB share, were not measured. A refusal that could not undo names the
  folder that changed (the script's own, which may not be the scripts folder) and carries the error that caused it. A save never answers its caller with no
  script, nor with the script as it was: a save that is written while the scripts folder cannot be read says so ("Saved to …,
  but the scripts folder could not be read to list it"), so the REST and Designer save handlers no longer meet a null (a
  `NullPointerException`, or `success: true` on one Designer path) or an old copy. "Scripts folder … was replaced by another
  folder" is logged only when it was, not for a folder only removed or made. The legacy `index.json` migration makes folders
  the same way and refuses a script in a linked folder (it wrote outside the tree). `index.json` is now archived before
  anything is written, and the scripts are migrated from the copy read: if the archive move fails (another program holding
  `index.json` open), nothing is migrated and the next start tries again, so no start brings back a script deleted since. Each
  entry is read on its own. One that cannot be read or migrated (empty, of the wrong JSON type, with no name, in a linked folder,
  with the same name and folder, in any case, as one already migrated or already there in this run, or as a `.py` already in
  that folder in another case, on any file system, case-insensitive ones such as NTFS and APFS included, or a write that fails,
  even part-way) is recorded as it was in `index.json.refused-<time>`
  (logged; it is in the archive too), and a `.py` this run made for it is removed; if that list cannot be written, no empty one is
  left. An existing `.py` is not overwritten, except one with no sidecar whose code is the start of the entry's (a migration cut
  short between the two): that one is finished, with its metadata, through a temporary file moved into place, so a failed
  write leaves it as it was (when its code is already whole only the sidecar is written). Each entry's folder takes the spelling
  already on disk (as the folder's listing spells it, a folder chosen over a file differing only by case), in any case, as a
  save does: entries in `F` and `f` used to make two folders on a case-sensitive file system,
  and a later save of `F/x` went into the hidden copy while reporting success. No
  single entry stops the migration or the repository's start (an empty entry used to throw out of the constructor, leaving
  saved scripts off for the run; one entry of the wrong type stopped the whole migration at every start). A start cut short
  during the migration (killed, power lost) leaves the entries it had not written only in the archive (`docs/KNOWN_ISSUES.md`
  says how to recover them). A save whose own undo fails, a write-back that finds its file's folder gone included, says the save
  is split and which files were not put back.
  `ScriptsFolderLinkTargetTest`, `ScriptsFolderLinkChainTest`, `ScriptsFolderSwapTest`, `ScriptsFolderSaveRaceTest`,
  `LegacyIndexMigrationLinkTest`.
- **Known limit, now documented: keep the scripts folder on a local file system.** A change inside the tree that the kernel
  does not report to inotify (NFS or SMB/CIFS edited from another host, FUSE, a Docker Desktop bind mount edited on the host side)
  is seen only after a save or delete through the module, a change of the scripts folder itself, or a restart; folders beyond
  `fs.inotify.max_user_watches` are not watched. There is no tree polling. These were measured on Linux; on a macOS gateway the
  JDK's watch service polls (about 10 s), and on Windows a folder has no file key, so a target swapped by two renames is not
  seen there (a changed real path, the root removed, or a save still is). `docs/KNOWN_ISSUES.md`, README.
- **A save just after the scripts link is re-pointed lands in the new target.** The root changed only in the watcher's pass,
  250 ms or more after the change: a save in between wrote into the old target, reported success, and vanished from the list
  after the pass. Every save, delete and reload now finds the root again under the lock first. `ScriptsFolderLinkTargetTest`.
- **A save into a folder of the tree that is itself a link is refused.** `scripts/Inner -> /elsewhere` and a save to folder
  `Inner` wrote `/elsewhere/x.py`, reported success, and the script was never listed (the walk does not follow links). Such a
  save is now refused with a message naming the linked folder, before anything is written; the folder's real path must also be
  inside the real scripts folder after it is made. (Planting the link needs filesystem write, the trust boundary.) A link that
  points inside the tree is refused too, with a message that says only that it is a link: the scan does not follow links, so a
  script saved through it would be listed under the link's target, not the folder it was saved to.
  `ScriptsFolderLinkTargetTest`, `ScriptsFolderLinkChainTest`.
- **A dangling or looping scripts link, or one to a file, no longer disables saved scripts for the whole run.** At start
  `Files.createDirectories` threw `FileAlreadyExistsException` and the repository was never made, so every script route failed
  until a restart (5.0.0 the same). The repository now starts with one warning and lists nothing; a save is refused with what is
  wrong ("a symbolic link that cannot be followed to a folder": its target is missing, it loops, or it leads to a file), not a
  raw exception, at start or once a link starts to loop while running; and once the link leads to a folder (its target made, the
  loop mended, the file replaced by a folder) its scripts are loaded without a restart. A plain scripts folder replaced by a file
  while running is refused the same way ("is a file, not a folder"), not with a raw `FileAlreadyExistsException`.
  `ScriptsFolderLinkTargetTest`, `ScriptsFolderLinkChainTest`, `ScriptsFolderSwapTest`.
- **A module shutdown that lands during a watcher pass logs no warning.** If the repository closed while a pass was cancelling a
  watch key or registering a folder, the closed watch service's `ClosedWatchServiceException` was logged as "Script watcher pass
  failed" with a stack trace at every such shutdown. It is now treated as the shutdown it is: the thread ends with no warning.
  `ScriptWatcherPassTest` closes the repository inside a pass and checks nothing is logged at warn level or above.
- **A folder moved out of the tree and left as a link at its old name is no longer watched.** The check that cancels a watch
  outside the tree reads the folder without following links; `ScriptWatcherMoveTest` now fails if it follows one.
- **The run limit is per signed-in user, and a refusal is a 429 (GAS-583).** The 100 runs a minute were counted per remote
  address, so every user behind one reverse proxy shared one count, and the refusal reached the caller as an HTTP 500. The
  count is now kept per signed-in gateway user (per address only for a caller with no gateway session), and the 101st run is
  answered `429` with a `Retry-After` header (seconds until that user's minute ends).
- **The gateway web page asks for its session token once (GAS-583).** Views that needed a token at the same moment each sent
  their own `POST /auth/session` (three as the page opened); they now share one request.
- **The pre-commit hook no longer fails or compiles (GAS-588).** Its stale `cd python3-integration` / `cd -` pair failed with
  "OLDPWD not set" under `set -e`; both are gone, with the `./gradlew compileJava` step (the test suites build the module).
- **The build reads the sources as UTF-8 on any host.** No build file set the Java source encoding, so on a host with no
  UTF-8 locale the Script Console's run header compiled as three U+FFFD characters instead of U+25B6. `options.encoding =
  "UTF-8"` is now set for compiling and Javadoc in every subproject; `SourceEncodingTest` fails if a compiled class loses it.
  The Designer and Vision suites compile their probe and RPC helper as UTF-8 too: on such a host they stopped before the
  Designer or client started.
- **The Diagnostics page fits 1366x640.** Avg Latency, Max Latency and Error Rate sat below the fold. Process Pool and
  Execution Metrics now sit side by side, the metrics as six cards, and Raw Diagnostics opens in a popup from the page
  header; only the module log scrolls. A live browser test fails if any metric card is outside the window or the page scrolls.
- **Designer autocomplete lists whole names.** Entries read from the middle of the word ("an - mean", "dian - median")
  because the list showed Jedi's remainder of the word; choosing one would have replaced `statistics.me` with `an`. Entries
  now read `mean - function` and insert the whole name in place of the part typed after the dot. The list is as wide as its
  longest entry, and the description pane wraps to its width with explicit ModernTheme colours, so the name at its top is
  no longer pale on pale.
- **Python ints come back as ints.** The gateway read every number from the Python bridge as a Double, so `{'days': 30}`
  reached Jython callers, the REST API and the Designer as `days=30.0`. Ints are now Integer (Long or BigInteger when
  larger) and floats stay Double, in gateway scope and in the Designer and Vision `system.python3.*` alike. A Jython
  script that divides such a result now divides whole (`30 / 7` is `4`); write `30 / 7.0` for a fraction. The Designer
  Console and the REST `result` field show a non-string result as JSON (`{"days":30}`) rather than Java's `{days=30}`.
- **The Dashboard fits 1366x640.** Its cards wrapped three to a row, so Execution Metrics sat alone on a second row, the
  "Python found" banner was cut at the bottom and Quick Actions were below the fold. The four cards now share one row (wider
  screens leave the room beside them rather than stretch them), the banner wraps a long path whole, and while Python is
  starting or has failed the Dashboard no longer repeats the app-wide banner. A live browser test fails if any card, the
  banner or a Quick Action lies outside the window, the cards do not share a row, or the page or Dashboard scrolls.
- **The Scripts page's Refresh button is whole.** The filter box kept its input's default width, pushing the Refresh scripts
  button past the tree panel's edge, where it was clipped. Every Web UI page (Dashboard, IDE, Scripts, Python Versions,
  Packages, Diagnostics, Logs) is now checked at 1366x640 for page scroll, stray scroll bars, and components cut by the
  window or clipped by a panel, and the check fails if a sidebar page is left out.
- **The Designer Diagnostics log shows the Level column whole.** It was pinned at 45 px and read "Le..." and "IN...". Time
  and Level are now exactly as wide as their header and widest value need in the table's own fonts, refitted when a font
  changes.
- **An audit record keeps a script's line breaks visible.** A two-line script showed as
  `Details=import statisticsstatistics.me` in the Designer's log: the raw line break went into the log and a one-line row
  drew it as nothing (and could forge a separate log line). Audit details now write a line break as `\n` (a backslash of
  the script's own as `\\`), so `GET /logs`, the Logs and Diagnostics pages and the Designer show
  `import statistics\nstatistics.mean(...)`; the Designer's log also draws any older record's line break as `\n`.

## [5.0.0] - 23/12/2026
### Removed (breaking)
- **Execution from outside a gateway login.** The admin API key (`ignition.python3.admin.apikey`), the
  `X-Python3-Admin-Key` header, the IP allow-list and trusted-proxy settings, and the HTTPS requirement that went
  with them. The routes the web page uses still work for a signed-in gateway user.
- **Script signing** (`Python3ScriptSigner`, `ignition.python3.enforce.signatures`). The key came from the path and host
  name and signatures were recomputed on load, so it detected nothing. `signature` is gone from script data.
- **Prometheus endpoint, alert rules, circuit breaker and history routes**, and the Grafana dashboard:
  `/monitoring/prometheus`, `/monitoring/alerts`, `/monitoring/circuit-breaker`, `/metrics/alerts`, `/metrics/historical`.
  The Diagnostics page, logs and pool health stay. With the breaker gone, a run of failures no longer rejects calls.
- **The standalone page** (`standalone.html`) and its two "Dedicated Page" buttons.
- Python 3.9 and 3.10 (end of life) are no longer offered; an installed one keeps working. 35 routes (was 39).
- `Python3Rpc.eval`, which nothing called: the Designer's and Vision's `system.python3.eval` goes through `scriptingCall`.

### Added
- **`system.python3.*` in the Designer Script Console and in Vision client scripts**, with script hints, over module
  RPC (new `client` scope and hook, which now declares a dependency on the Vision module). The docs told users to try them there; they did not exist. Run in the real 8.3.10 Designer by `tests/designer.js` and in a real 8.3.10 Vision client by `tests/vision.js`.
- `callScript(path, args)` (two arguments). Jython chooses overloads by argument count and the natural call failed
  with "expected 1 or 3 args; got 2". `callScript(path, args, kwargs, pythonVersion)` runs on a chosen Python, and a
  script runs on the Python saved with it. An unavailable version is now an error, not a silent fallback to the default.
- **Roles.** `/scripts/save`, `/scripts/delete`, `/call-script` and `/pool-size` need roles, not just a login: authors
  (`Administrator`, `Designer` by default) and, for the pool size, administrators. `ignition.python3.roles.author` and
  `.admin` name the roles on gateways whose identity provider calls them something else. A refused caller gets a 403
  naming the roles; the web page shows it in a banner instead of failing quietly.
- **`GET /status` and a Dashboard card/banner** saying whether a Python was found, where it came from, and when not,
  why and how to fix it (an offline gateway used to show "Running" with no pool and the reason only in the log).
- PyPI search through PyPI's supported interfaces (the project list from the Simple API, cached weekly, and the JSON
  API). `pypi.org/search` answers a plain client with a challenge, so the old scrape returned nothing. A search that
  cannot run now says so instead of showing no results.
- Web IDE: Save As is one dialog with a folder; unsaved-changes markers; Clear and Load ask before discarding;
  Ctrl+S saves; switching views keeps the code; autocomplete from Jedi on the gateway.
- Live test suites (`node tests/run.js`): REST, permissions, web page, project scripts, restart, offline first hour.
- **Designer suite (`node tests/designer.js`)**: the real 8.3.10 Designer in a container (`tests/designer-image`), signed in to a
  throwaway gateway and driven by X input, with a read-only probe agent (`tests/designer-probe`). 21 tests cover the Tools menu,
  every Script Console button and shortcut, the Diagnostics dialog, the Project Browser's three node menus, every `Python3Rpc`
  method and `system.python3.*` from the Designer's own Script Console, each checked where the result lands.
  `node tests/designer-screenshots.js` recaptures the `designer-*.png` pictures from it.
- The rig mounts a case-insensitive folder (ciopfs) into the gateway at `scripts/CaseFold` when the host has ciopfs and FUSE, so a
  case-only folder rename is tested as it behaves on Windows and macOS.
- The audit log now records `callScript`, and is one JSON object per line as documented.

### Fixed
- **A web page opened in a busy minute could not save, rename or delete.** `POST /auth/session` counted against the
  100-a-minute run limit, which is kept per address, so anything else running from that address (another tab, a script,
  every user behind one proxy) could get the page refused its token ("Rate limit exceeded"), and every change it then sent
  failed. Issuing the token runs nothing and is no longer counted; `exec`, `eval`, `call-module`, `call-script`, `example`
  and `check-syntax` still are.
- **`system.python3.*` from a Vision client was refused on every call** ("client is missing required permission"): Ignition's
  8.3 RPC router lets a client session reach only methods marked `RunsOnClient`. `scriptingCall` is now marked; the module's
  role check then decides (author role for exec, eval and callModule; a login for callScript). Found by the new Vision suite.
- A client session with no signed-in user is refused every `system.python3.*` call before the role lists are read, so the
  empty default `callScript` list ("any signed-in user") cannot admit it (review 9, N32; defence in depth: Ignition 8.3.10
  issues a Vision session only at sign-in). Unit-tested; the Vision suite checks live that a client that has not signed in, or
  has signed out, is refused and a signed-in one is not.
- `SECURITY.md` links the repository's private advisory form (`Gaskony-Ignition/module-python3`) and says the audit line
  records the user for Vision client calls as well as Designer ones.
- A refused case-only folder rename (two folders differing only by case, both holding an entry of the same name) no longer
  leaves a new empty folder or moves a first level before refusing; the message names the two folders that clash.
- **Project Browser Delete did nothing** (script and folder): the confirmation could not be made with no parent window and threw a
  NullPointerException. It now asks and deletes.
- **Ctrl+Enter in the Script Console editor did not run the code**: the editor binds Ctrl+Enter to complete-word, and its own binding
  wins. Ctrl+Enter is now bound on the editor too.
- Diagnostics > Environment in the Designer said "No versions reported" while the pool ran the Python the module downloaded. It
  lists every Python the pool runs.
- Export as .py from the Project Browser failed silently (for example on a folder it cannot write); it now says why.
- Renaming a folder, or deleting its last script, left empty directories behind on the gateway. They are removed.
- **A case-only folder rename** (`RvBeta` to `rvbeta`) renames the folder itself, through a temporary name, so files in it that are not
  scripts go with it, and so it also happens on a case-insensitive file system (it used to do nothing there).
- A Save after someone else renamed the script only in case (`report` to `Report`) is refused with "it was renamed to 'Report'", not
  "a script named 'Report' already exists".
- The version stamp an editor holds covers the description and Python version as well as the code: a stale Save after someone else
  changed only the description is refused, not allowed to put the old description back.
- **Overwrite** after a "changed by someone else" refusal (web IDE and Script detail) sends `expectedHash: "*"`: it overwrites only a
  script that is still there, so a script deleted while the choice was open is not brought back. The Script detail panel keeps the
  edit open after a refused or cancelled save and says why (it used to replace the panel with the error).
- **A script is identified by its folder and its name.** Earlier in this release a save into another folder deleted any other
  script of the same name (case-insensitively), which would have removed another folder's `__init__`. A save now replaces only
  the script at its own folder and name; a move or rename happens only when the caller names the script being moved
  (`previousPath`, RPC and REST); a same-name save that differs only by case in one folder is refused (409); a bare name found in
  several folders is ambiguous for load and delete (409) until the folder is given. The web page and the Designer pass the folder.
  The Designer Script Console still loaded and saved by bare name (so saving `Weekly/report` overwrote a top-level `report`, and
  a refused load of an ambiguous `__init__` was read as "new script" and written to the top level). It now keeps the loaded
  script's exact path (`Folder/Name`, or `/Name` at the top level, which never matches a folder's script), a refused load or
  save is shown as an error, only "not found" means a new script, and the Load list shows `Folder/Name`.
- **Script and folder names are checked as file names, not against SQL words.** `create_report`, `update_tags` and a folder called
  `Select` were refused because the name contained a SQL keyword, though nothing here builds SQL. A name or folder segment is now
  refused only if it cannot be a file on every file system: `.`, `..`, `..` inside, a leading or trailing space or dot, an empty
  segment (`a//b`), or a Windows device name (`CON`, `NUL`, `COM1`).
- The Install from PyPI dialog sent a typed constraint (`>=1.16`) as `six==>=1.16`, which can never install. A constraint that
  starts with an operator is used as typed; a bare version from the PyPI list still pins with `==`.
- **New Script, Save As and New Folder never replace an existing script.** Web page New Script (and the Designer's, which always did)
  wiped a script of the same name and said "created". Creating is now a create-only save (`createOnly` on `/scripts/save`,
  `createScript` over RPC): the gateway answers 409 and changes nothing when the folder and name (any case) are taken, in one
  locked step so two users cannot race it. The web page and the Designer (New Script, New Folder, Console Save As, web
  Save As) show the refusal. Project Browser rename and delete failures now show the gateway's message too, and the Console's
  Save refuses (with a message) when its script was renamed, moved or deleted meanwhile, instead of writing the old one back.
- **Import .py** replaced a script of the same name without asking and said "imported". It is a create-only save now; on a clash the
  modal names the script that exists and offers **Replace the existing script** as an explicit choice.
- **Two people editing one script:** the later Save used to replace the earlier edit silently, and a Save of a script renamed or deleted
  meanwhile wrote the old one back. An editor now sends the version stamp (`hash`) it loaded (`expectedHash` on REST,
  `saveLoadedScript` over RPC); the gateway refuses with 409 when the script changed or is gone. The web IDE and detail panel offer
  overwrite on a confirm; the Designer Console offers Reload, Overwrite or Cancel. Which callers may replace a script is listed in
  `docs/TESTING.md`.
- `tests/rig.js` accepts `PY3_MODL=<signed .modl>` for a release run (see `docs/TESTING.md`); not yet run on a signed file.
- A folder renamed only in case (`Alpha` to `alpha`) was duplicated on Linux; its scripts are moved and the old folder removed.
  A case-only script rename moves the files (it used to delete before writing). A plain save naming a folder in another case
  uses the folder that is there.
- Web page **New Script** created nothing but said "Script created successfully" (the gateway refuses empty code and answered
  `200`). A new script now starts with a comment line, the page checks the answer, and a request the gateway refuses as
  invalid is `400`, not `200`.
- A case-only rename (`report` to `Report`) that names its source is allowed; before, it was refused as a name clash.
- A Designer folder rename onto a folder that holds a script of the same name (two `__init__`) used to stop part way and leave
  the folder split. The clashes are found first and the whole rename is refused, naming them.
- Two files in one folder that differ only by case (copied in by hand): one was hidden without a word. Diagnostics names both
  (`scriptWarnings`; upgrade note: after an upgrade from 4.x, open Diagnostics once and rename or remove one of each pair).
- Hot reload could miss a folder created while another change was being processed, so a later delete or edit in it went
  unseen (a script stayed listed after its file was removed). Every folder is registered again before each reload.
- The RPC role check read the session's roles from the wrong type, so every Designer save, rename, move and delete and every
  Vision exec/eval/callModule would have been refused, Administrator included. It reads `ClientReqSession.User` now.
- Script errors now say what to do: no Python found (the reason and the first fix, from the same status as the
  Dashboard), all N processes busy (raise the pool size), ran longer than N s, stopped by the CPU limit (and the setting).
- A package install that failed on a second Python used to report plain success; the result now names each Python that
  did not get it, and a system Python that refuses pip (PEP 668) says so and what to do. A Python added later does not
  receive earlier packages; the install message says so.
- On Windows the per-process CPU limit was cumulative and would kill a warm worker after 60 s in total; it is gone there
  (memory is still capped). The per-run CPU limit is Linux and macOS only, and is a runaway guard, not a sandbox.
- `/check-syntax`, `/completions` and `/example` need an author role like `/exec`; PyPI search too, and its first
  download of the project list runs on its own thread, not the request's.
- A removed 4.x setting still present is warned about once each at start-up.
- A Designer save applies the same name, code and folder limits as the web page, and the RPC takes `pythonVersion`. The
  Designer client now sends the loaded script's own author, folder, version and Python (it used to send "Unknown" and
  "1.0"), and a save into another folder saves it there without touching any other script (see the identity entry: a move needs `previousPath`). Unit-tested on the gateway and in the Designer client's field
  logic; the Designer itself has not been run on this build (steps in `docs/TESTING.md`).
- **Who may use `system.python3.*` over RPC is decided on the gateway.** A Vision client user needs an author role for
  `exec`, `eval` and `callModule` (`ignition.python3.roles.client.exec`); `callScript` of a saved script needs only a
  signed-in user (`ignition.python3.roles.client.script`). A Designer session may use all. Saving or deleting a
  script over RPC now needs the same author role as the web page.
- A Designer save (and a REST save that names no Python) dropped the script's saved Python, folder, description and
  version; they are kept now.
- `web-ui/package-lock.json` carried an old version; `syncVersion` now updates it.
- Saving a script loaded from a folder wrote a second copy at the top level and blanked its description.
- Installing a Python version said "success" but its processes did not start until a restart; uninstalling now stops
  them. The default Python is saved at first start (`data/python3-integration/default-python.txt`) and used after every
  restart, so a Python installed later from the Versions page cannot replace the one the module downloaded (an earlier
  4.x-to-5.0.0 build of this entry fixed that only when `ignition.python3.path` was set).
- The module's page was taller than the window (769 px in 640 px), pushing the status bar and the sidebar's collapse
  button out of sight; it now fits the window.
- `ignition.python3.path` was honoured only when the file was inside a venv; any working interpreter now wins, as documented.
- ARM Linux gateways were offered the x86-64 build (`linux-arm64` now).
- The CPU limit (`RLIMIT_CPU`) was set once per warm process, so a worker died after 60 s of CPU spread over many
  runs; it is now armed for each execution.
- Packages installed after start (Jedi, on first boot) were invisible to warm processes until a restart, so
  completions failed on a fresh gateway.
- A 3.13 interpreter was once labelled 3.11 (the label was read from the first output line, and fell back to 3.11 on anything unexpected); it is now read from the last line that looks like a version.

### Changed
- CPython builds refreshed to python-build-standalone release 20261215 (looked up on 23/12/2026): 3.11.18, 3.12.16,
  3.13.18, 3.14.11, each with a pinned SHA-256; the project's address is now `astral-sh/python-build-standalone`.
- Docs reduced to five pages plus the REST list (INSTALL, FIRST_STEPS, SCRIPT_FUNCTIONS, SECURITY, TROUBLESHOOTING);
  the 4.x-era guides are deleted. SECURITY.md states plainly that anyone who can edit a project or holds the role
  runs code as the gateway's OS user, that there is no sandbox, and what is downloaded by default.
- The page is at **Home → Python 3 → IDE**; the docs said Config.

### Not changed, for the owner to decide
- Installing packages and Pythons needs the author role, not the administrator role, as before; the charter calls
  this admin-only.

## [4.6.9] - 2026-12-11
### Fixed
- **Web UI: dashboard "Open Terminal" button removed.** It navigated to a `terminal` view that
  never existed, so it only redisplayed the dashboard; the only terminal the module had was the
  interactive shell removed in 4.6.8.
- **Web UI: Logs page is reachable.** `LogsView` was built against `GET /api/v1/logs` (still
  served) but never mounted; it now has a Logs entry in the sidebar.

## [4.6.8] - 2026-12-11
### Security
- **Removed the `/shell-interactive/create|exec|close` routes** and `Python3InteractiveShell`.
  They started a Python REPL as the gateway OS user for any gateway-authenticated session,
  without the token, HTTPS or IP-whitelist checks `/exec` enforces, and nothing in the web UI or
  Designer called them.
- **Admin IP whitelist could be spoofed with `X-Forwarded-For`.** The client address was the
  first `X-Forwarded-For` value whatever the peer, so any caller could claim an allowed address.
  It is now the socket's remote address; the header is read only when that peer is in the new
  `-Dignition.python3.admin.trusted.proxies` list (IPs or CIDRs), using the right-most entry that
  is not a trusted proxy. Behind a reverse proxy, set that property to the proxy's address.
### Fixed
- **Audit events now name the Designer user.** Script Console runs are audited with the Designer
  session's username and address instead of `UNAUTHENTICATED`/`LOCAL`. Gateway-script and REST
  executions have no session on the call and are recorded as `no user (gateway script or REST)`
  / `n/a`.
### Documentation
- README and CLAUDE.md endpoint lists now cover all 39 REST routes.
- `docs/TESTING.md` action inventory; `docs/CODE_COVERAGE.md` corrected from a real run.
### Tests
- Removed `Python3RestEndpointsTest`, which exercised the process pool, not the REST handlers
  (`Python3ProcessPoolTest` and the handler tests already cover what it did).

## [4.6.7] - 2026-11-26
### Fixed
- **Designer Script Console: run time always read "completed in 0ms".** Neither the Designer RPC
  nor `/api/v1/exec` sent an execution time; both now send `executionTimeMs`, the wall time of
  the run on the gateway.

## [4.6.6] - 2026-11-25
### Fixed
- **Designer: the Python 3 Script Console would not open in 4.6.5** (`NoSuchMethodError:
  AutoCompletion.setDescWindowVisibility`). The Designer ships its own RSyntaxTextArea 3.3.2,
  AutoComplete 3.3.1 and RSTAUI 3.3.1 (`lib/core/designer`) and those load ahead of a module's
  copies, so the 4.x jars 4.6.5 shipped were never used and the 4.x-only call failed. The module
  now compiles against exactly the Designer's versions and no longer ships its own.
- **Web UI: Delete and Rename of saved scripts did nothing.** The UI sent `DELETE` to
  `/api/v1/scripts/delete/:name`, which the gateway has only accepted as `POST` since 3.6.5;
  rename left the old script behind for the same reason.
- **Web UI dashboard: Total Executions always read 0.** It read `totalExecutions` where
  `/api/v1/metrics` sends `total_executions`, and that endpoint read counters nothing
  increments; both now use the process pool's live counts (the same source the Designer's
  Diagnostics moved to in 4.4.0).
- **Web UI dashboard:** an unreachable gateway now shows the error message instead of an empty
  "loaded" dashboard.
- **Web UI Versions:** the install path is shown again; it comes from `/api/v1/versions`.
- **Web UI Diagnostics: Execution Metrics always read 0**, for the same camelCase/snake_case
  mismatch the dashboard had.
- **Web IDE: the version picker left out the bundled default (3.11)** and selected an add-on
  version, which falls back to the default until its pool starts. It now lists the versions with
  a running pool and selects the default.
- **Web IDE and Designer console: a script that set `result` lost everything it printed.**
  `/exec` and the Designer RPC now return the printed output next to the result, and both
  consoles show it above the result. `system.python3.exec` still returns only the result.
- **Execution metrics counted a script that raised as successful**, so the error rate never
  moved; the pool counted round trips. A Python exception now counts as a failed execution (it
  still does not trip the circuit breaker, which is for pool faults).
- **`/metrics` min and max execution time were always 0**: they read counters nothing updated.
  They now come from the pool's recent samples, like the average.
- **Designer console:** the "Run a script to see output here" placeholder no longer stays under
  the first run's output, and a script with neither `result` nor output shows "(no output)"
  instead of a parse error.

## [4.6.5] - 2026-11-25
### Changed
- Dependencies upgraded to latest stable:
  - **Build:** Gradle wrapper 8.10.2 → 9.9.2; SpotBugs plugin 6.4.8 → 6.5.13; OWASP
    dependency-check plugin 12.2.0 → 13.0.0; Checkstyle 10.26.1 → 14.4.0 (runs on a
    Java 21 toolchain; compilation stays on Java 17); JaCoCo 0.8.11 → 0.8.16.
    `io.ia.sdk.modl` stays 0.5.0 (latest).
  - **Bundled (Gateway):** Gson 2.14.0 → 2.15.0 (pulls error_prone_annotations
    2.48.0 → 2.50.0).
  - **Bundled (Designer):** RSyntaxTextArea 4.0.1 → 4.0.2, AutoComplete 3.3.3 → 4.0.0,
    RSTAUI 3.3.2 → 4.0.0. AutoComplete 4 replaced `setShowDescWindow(true)` with
    `setDescWindowVisibility(DescWindowVisibility.ALWAYS)`.
  - **Test:** Mockito 5.23.0 → 5.24.0, Awaitility 4.2.2 → 4.3.0, slf4j-simple
    2.0.18 → 2.0.20.
  - **Bundled Python wheels (cp311):** jedi 0.19.2 → 0.20.1, parso 0.8.5 → 0.8.7,
    requests 2.32.5 → 2.34.2, urllib3 2.5.0 → 2.8.0, certifi 2025.10.5 → 2026.11.20,
    charset-normalizer 3.4.4 → 3.5.3, idna 3.11 → 3.20, numpy 2.3.4 → 2.4.6,
    pandas 2.3.3 → 3.1.1, matplotlib 3.10.7 → 3.11.2, python-dateutil 2.9.0.post0 →
    4.0.0, pytz 2025.2 → 2026.6, tzdata 2025.2 → 2026.6, fonttools 4.60.1 → 4.68.0,
    kiwisolver 1.4.9 → 1.5.1, packaging 25.0 → 26.4, pillow 12.0.0 → 13.0.0,
    pyparsing 3.2.5 → 3.3.3. numpy (2.5.x) and contourpy (1.4.x) latest releases
    need Python ≥ 3.12, so they stay on the newest cp311 builds (2.4.6, 1.3.3).
    **pandas 3 changes script behaviour**: Linux gateways already got pandas 3 from
    PyPI; Windows gateways get it when the `datascience` bundle is next installed.
    See [Known issues](docs/KNOWN_ISSUES.md#scripts-written-for-pandas-2) for what to
    change in existing scripts.
  - **Web UI:** ESLint 9 → 10, @eslint/js 9 → 10, eslint-plugin-react-hooks 5 → 7,
    eslint-plugin-react-refresh 0.4 → 0.5, globals 16 → 17, TypeScript 5.9 → 6.0,
    webpack-cli 5 → 7, jsdom 24 → 31, @testing-library/react 14 → 16 (+
    @testing-library/dom 10), @testing-library/jest-dom 6 → 8, lucide-react 0.575 →
    1.79, rimraf 6.1.3 → 6.1.4, plus minor/patch updates. React stays on 18.3.1 (the
    Gateway's SystemJS loader needs React's UMD build, removed in 19).
  - CI Node 20 → 22 (Vitest 5 and jest-dom 8 require it).
  - eslint-plugin-jsx-a11y 6.10.2 (latest) does not yet declare ESLint 10 as a peer; an
    npm `overrides` entry scoped to that plugin points its peer at the root ESLint, and
    its rules run as before. react-hooks 7's new React Compiler rules
    (`set-state-in-effect`, `immutability`, `preserve-manual-memoization`) report as
    warnings, not errors.
### Fixed
- Dependabot: `minimatch` < 11.0.1 (via rimraf → glob and typescript-estree) and the
  `glob` 9.0.0–14.0.1 advisory are cleared; `npm audit` reports 0 vulnerabilities.
- The Windows bundle shipped a manylinux `charset_normalizer` wheel; it now ships the
  `win_amd64` one.
- `:gateway:npmInstall` declared its inputs relative to `gateway/`, so a clean
  checkout failed input validation unless `npm ci` had been run first.

## [4.6.4] - 2026-09-27
### Fixed
- Installing Python 3.13 no longer fails: `PythonDistributionManager`'s tar-extraction
  per-file size cap was 100 MB, and 3.13's `libpython3.13.so.1.0` is 103.7 MB. Raised
  the cap to 512 MB (total uncompressed cap raised in step, 500 MB → 1024 MB, so it
  stays >= the per-file cap) — both still refuse an oversized/zip-bomb-style tarball.

## [4.6.3] - 2026-09-24
### Fixed
- Gateway Web UI now meets WCAG 2.1 AA across all six views (Dashboard, IDE, Scripts, Python Versions, Packages, Diagnostics): raised `--text-muted` off Catppuccin overlay0 (measured 3.6-3.8:1) to overlay2, fixed the sidebar's active-item text and version tag contrast, raised every sub-11px text size to 11px, added a global `:focus-visible` ring so components that suppress `outline` on `:focus` still show one, gave the code editor's comment colour and focus ring proper contrast plus an `aria-label` on its actual textbox role, made the diagnostics log panel a focusable scrollable region, and added keyboard support (`tabIndex` + Enter/Space) to every non-button `onClick` — script rows, folder headers, script action icons, the inline pool-size editor and the PyPI search result expander.
- `build.gradle.kts` `syncVersion` now also covers `web-ui/src/components/Sidebar.tsx`'s `FALLBACK_MODULE_VERSION`, which every prior release left stale.

## [4.6.2] - 2026-08-10
### Fixed
- Package/distribution install/uninstall routes now require ADMIN/DESIGNER_ADMIN and CSRF validation, matching `/exec`; previously any authenticated user could trigger arbitrary code via package build hooks.

### Documentation
- `SECURITY.md` now lists the package and distribution endpoints as requiring authentication.

## [4.6.1] - 2026-07-30
### Fixed
- Designer `rsyntaxtextarea`/`autocomplete`/`rstaui`/`flatlaf` moved to `modlImplementation` so they actually bundle into the `.modl` instead of silently falling back to the platform's older copies; dead `flatlaf` dependency removed entirely.
- Designer `slf4j-api` pinned to 2.0.12 to match the platform's actual bundled copy.

### Changed
- Gson moved to `modlImplementation` 2.14.0; `jakarta-servlet` bumped to 6.0.0; `commons-compress` to 1.28.0; test stack bumped to `junit-jupiter` 5.14.4, `mockito` 5.23.0, with an explicit `junit-platform-launcher` 1.14.4 pin.

## [4.6.0] - 2026-07-30
### Added
- `GatewayHook` overrides `isMakerEditionCompatible()` to return true, so the module now runs on Ignition Maker Edition.

## [4.5.3] - 2026-07-06
### Fixed
- Dark-mode Script Console syntax colours are now built programmatically in Java instead of loading an XML theme resource that silently failed under the Designer's module classloader.

## [4.5.2] - 2026-07-06
### Fixed
- Uninstalling an individually PyPI-installed package (not a catalogue bundle) now falls back to a direct pip uninstall instead of failing with "Failed to uninstall".

## [4.5.1] - 2026-07-06
### Fixed
- Package install/uninstall now runs against every installed Python distribution, not just the default.
- Search-PyPI Install button now shows a spinner/progress toast during long installs.

## [4.5.0] - 2026-07-06
### Changed
- Saved scripts moved from a single `index.json` blob to per-script `.py` files + `.meta.json` sidecars with filesystem hot-reload (no module restart needed to pick up gateway-side edits).
- Existing `index.json` stores auto-migrate to the per-file layout on first startup.
- Script signatures are now recomputed from file contents on load.

## [4.4.0] - 2026-07-06
### Added
- In-app Help dialog in the Script Console explaining the full authoring/calling workflow.

### Fixed
- Diagnostics dialog showed frozen/fake data for execution stats, impact level, health score and Python 3 CPU%; all now sourced from live pool metrics.
- Pool size read as 0 in the Designer due to a field-name mismatch (`poolSize` vs `totalSize`).
- `datascience` bundle packages (numpy/pandas/matplotlib) failed to import under the memory cap because multi-threaded OpenBLAS reserved excessive virtual address space; single-threaded BLAS env vars now set and default memory cap raised to 2048 MB.
- Script Console output was wiped on every run and the first run could be clipped; output now accumulates with newest first, and the pane opens at a readable split.

## [4.3.6] - 2026-07-04
### Fixed
- Web UI package installs for any bundle except "jedi" failed with a missing-wheel error; `installPackage` now scans the module's actual bundled wheel directory as the source of truth and falls back to PyPI install for anything not bundled for the platform.

## [4.3.5] - 2026-07-04
### Fixed
- A clean gateway with no system Python could never start the process pool: checksum pins for distribution downloads were never populated, and the tarball extractor's blanket symlink ban rejected legitimate in-tree symlinks required by real CPython distributions. Both fixed; absolute/escaping link targets are still refused.

## [4.3.3] - 2026-07-04
### Removed
- Deleted the unreachable legacy standalone `Python3IDE` cluster (36 files, ~9,000 lines) — only ever instantiated by the dev test harness.

### Added
- Ctrl+F Find/Replace wired into the Script Console (previously implemented only in the deleted IDE cluster).

## [4.3.2] - 2026-07-04
### Fixed
- Diagnostics dialog now follows the console's theme toggle live, and the Environment tab's tables/buttons/labels now re-theme correctly in light mode.

## [4.3.1] - 2026-07-04
### Fixed
- Web UI Packages page always showed "0 installed / 0 total" because REST routes were mounted before the deferred-init thread created the package/pool managers; those services are now rewired into the live request context once created.

## [4.3.0] - 2026-07-03
### Changed
- Runtime `system.python3.*` scripting is now allowed by default (previously deny-by-default); administrators can disable fleet-wide via `ignition.python3.scriptingFunctions.allowed=false`.
- Designer exec/eval now use dedicated trusted RPC entry points that skip the runtime gate but keep full validation/audit.
- RPC gate hardened to also reject non-Designer client sessions.

### Added
- 8 new RPC methods mirroring the REST diagnostics/versions/distributions/completions endpoints.
- Diagnostics dialog and a read-only Environment tab added to the Script Console.
- `docs/getting-started/INTEGRATION_GUIDE.md`.

### Removed
- Designer slimmed by ~3,800 lines: Packages dialog, Python version install/uninstall dialog, Shell Command Mode/terminal, pool-size control and the Gateway-URL override setting removed — all owned by the Gateway web UI now.

### Changed
- Jedi autocomplete now requires explicit Ctrl+Space with a 1.5s fetch cap; syntax-error squiggles restored via RPC.

## [4.2.0] - 2026-07-01
### Fixed
- Designer "(Gateway unavailable)" / broken Project Browser and Script Console: the Designer's REST client carried no authenticated session. Designer↔Gateway calls now go over authenticated module RPC instead.

### Added
- `Python3Rpc` module-RPC interface and gateway `Python3RpcHandler` covering script list/load/save/delete, exec/eval, version, pool stats and health.

## [4.1.0] - 2026-06-29
### Fixed
- Subprocess stderr pipe-buffer deadlock: a dedicated stderr-drain thread now runs per executor so a chatty Python process can't fill the OS pipe buffer and block.

### Removed
- Deleted the dead, unreachable `InputValidator` "sandbox" (would have blocked legitimate Python 3 usage had it ever been wired in) and its tests.
- Removed the redundant `EnhancedAuditLogger` and unused `*WithContext` executor methods.
- Removed ~3,400 lines of confirmed-dead code: `AdaptivePoolSizer`, `ExecutorHealthMetrics`, `PriorityExecutionRequest`, `ExecutionPriority`, `ResultCache`, `ResourceLimits`, standalone `RateLimiter`.

### Documentation
- New `docs/architecture/ARCHITECTURE.md` with Mermaid diagrams, replacing the stale `OVERVIEW.md`.

## [4.0.1] - 2026-05-21
### Fixed
- Gateway web UI showed a stale version because `version.properties` was only bundled into `designer.jar`, not on the gateway classpath. Moved to the common scope so both gateway and designer resolve the same file.

## [4.0.0] - 2026-05-16 — UNRELEASED
### Breaking
- Java packages renamed from `com.inductiveautomation.ignition.examples.python3.*` to `com.gaskony.python3.*`; any customer code referencing the old FQNs needs updating.
- `RESTRICTED` execution mode removed (bypassable AST filter); callers must migrate to `NORMAL` and rely on OS-level isolation.

### Changed
- Module ID unchanged; in-place upgrade keeps the same persisted state directory.

## [3.12.14] - 2026-05-14
### Fixed
- `requiredFrameworkVersion` changed from `"8.3"` to `"8"` — the 8.3.6 module-XML parser treats it as an integer and rejected the old value, blocking install entirely.
- Refreshed hardcoded version fallbacks in `DesignerHook.java` and `InformationDialog.java`.

## [3.12.1] - 2026-03-07
### Fixed
- Moved test dependencies out of the root `subprojects {}` block (version catalog accessors aren't available there) into gateway/designer build files.

### Changed
- Standardised `auto-tag.yml` version extraction and `tsconfig.webpack.json` test excludes to match the other modules; JaCoCo CSV output disabled.

## [3.12.13] - 2026-05-09
### Added
- Accessibility baseline: `prefers-reduced-motion`, skip link, accessible toast/`Modal` primitives, `jsx-a11y` lint rule.

### Changed
- Visibility-aware polling for `GlobalStatusBar` (suspends when tab hidden).
- `.gitignore` standardised to track `package-lock.json`.
- Documentation sweep: stale version references, dead links and Australian-English fixes.

### Refactored
- `Python3IDE` god class reduced from 3,854 to 646 lines via five extracted manager collaborators.

### Security
- Replaced the fake `RESTRICTED` sandbox with an Administrator role gate; removed the AST validator/filter and all silent-demotion paths.

### Tests
- `pr-checks.yml` gained a `gradle-check` job running JaCoCo/Checkstyle/SpotBugs; one `Thread.sleep` replaced with Awaitility.

## [3.12.12] - 2026-04-30
### Added
- Diagnostics log viewer with severity filtering; redesigned error boundary with retry.

### Changed
- Cross-module CSS variable standardisation; async Gateway startup so process-pool warm-up no longer blocks boot; migrated to Ignition-bundled Gson.

### Fixed
- Blocked pip argument injection in package install/uninstall.
- Deleted the residual `execShell` shell-injection sink.
- Added tar-slip protection, size caps and pinned SHA-256 verification on package extraction.

### Security
- `/auth/session` tokens now bound to the calling user's Ignition roles instead of "any authenticated user".
- Hardened `.gitignore` against committing signing/credential files.

### Notes
- Rolls up intermediate releases 3.12.2–3.12.11, which were not separately tagged.

## [3.11.0] - 2026-03-04
### Changed
- Flattened the Gradle project structure: moved `python3-integration/` contents to the repository root; consolidated docs and CI path references.

## [3.9.0] - 2026-03-03
### Changed
- Aligned Designer IDE visual style with the other modules: card headers, bordered content sections, and a combined diagnostics+logs filter toolbar.

## [3.8.3] - 2026-02-23
### Fixed
- Web UI package install/uninstall failed with 401 (only CSRF token sent, not the Bearer token); package catalog never showed installed status.

## [3.8.2] - 2026-02-22
### Changed
- Rewrote `Python3ScriptModule.properties` scripting-function docs with usage guidance, examples, parameter types and common pitfalls; documented the previously-missing `getDistributionInfo`.

## [3.8.1] - 2026-02-22
### Fixed
- Gateway Web UI always showed a hardcoded stale module version because `/api/v1/version` never returned a `moduleVersion` field.

## [3.8.0] - 2026-02-22
### Added
- Gateway-scope test coverage raised from 19% to 51.7% (649 tests across 17 classes).

## [3.7.1] - 2026-02-22
### Added
- Extracted `CsrfProtection` and `IpWhitelist` into independently-testable classes with dedicated tests.

### Changed
- `Python3RestEndpoints` reduced from ~1,338 to ~1,066 lines.

## [3.7.0] - 2026-02-22
### Added
- Split `Python3RestEndpoints`'s 37 handler methods into `ExecutionHandlers`, `ScriptAndPackageHandlers` and `MonitoringHandlers`, plus a shared `EndpointContext` dependency holder.

### Changed
- `Python3RestEndpoints` reduced from 3,177 to ~1,338 lines.

## [3.6.15] - 2026-02-22
### Removed
- Deleted the permanently-disabled `handleShellExec` method (403-only since v2.9.0); its route constant remains so the path 404s cleanly.

## [3.6.14] - 2026-02-22
### Added
- `withHandler` wrapper applying security headers and exception handling to all 41 REST endpoints, removing ~800 lines of duplicated try/catch/finally.

## [3.6.13] - 2026-02-22
### Added
- New single-source-of-truth classes: `ApiEndpoints`, `JsonFields`, `PoolConfig` (common scope); `PreferenceKeys`, `ComponentThemeHelper`, `UiComponentFactory`, `Themeable`, `BaseModuleDialog` (designer scope); `ApiResponse` (gateway scope).

## [3.6.12] - 2026-02-22
### Fixed
- Removed `ThemeManager.applyDarkDialogTheme()`/`applyLightDialogTheme()`, which set 50+ global `UIManager` keys and polluted the whole Designer JVM; replaced with direct component-level colour calls. Rule established: never call `UIManager.put()` in this module.
- Enriched `Python3ScriptModule.properties` with full parameter/return documentation.

## [3.6.11] - 2026-02-22
### Changed
- `SectionPanel` gained card-style gradient headers; `DiagnosticsPanel` now implements a `Themeable` interface; dark dialog implementations consolidated onto a common base.

## [3.6.10] - 2026-02-22
### Added
- `ModernTheme.LIGHT_PRIMARY` / `LIGHT_SUCCESS` semantic colour constants.

### Fixed
- `InformationDialog` hardcoded fonts replaced with `ModernTheme` constants.

## [3.6.9] - 2026-02-21
### Added
- 32 new `ModernTheme` constants; all inline `Color`/`Font` construction across designer scope replaced with theme references.

## [3.6.8] - 2026-02-21
### Fixed
- Duplicate Script Console appeared on Designer reopen (registered in both `setupProject()` and `startup()`).
- Designer theme pollution scoped FlatLaf `UIManager` calls to module dialogs only.
- CSRF for the Designer REST client fixed via an `X-Source` header bypass.

### Added
- Logs tab in diagnostics showing recent gateway log entries; floating card-style section headers.

## [3.6.7] - 2026-02-21
### Fixed
- Version number missing from the Tools menu item.
- `PackagesDialog` infinite recursion crash (`getRestClient()` called itself).
- Rename/delete popup dialogs appeared behind the Designer window for lack of a parent frame.
- Light-mode output text was too light; darkened and made theme-aware on switch.

## [3.6.6] - 2026-02-21
### Fixed
- CSRF validation blocked Designer REST client operations (packages, delete, rename) when Bearer token acquisition failed; `X-Source` header now recognised as a secondary bypass.
- Output text was unreadable in light mode; split-pane divider stayed dark in light mode; run button was taller than other toolbar buttons.

### Changed
- Complete VS Code Dark+ palette overhaul across `ModernTheme`, the RSTA syntax theme and `InformationDialog`; scrollbars made invisible.

## [3.6.5] - 2026-02-21
### Fixed
- Theme toggle got stuck on light mode; script delete/rename failed (changed HTTP DELETE to POST for servlet compatibility); Packages dialog was inaccessible after IDE consolidation; version display showed a stale hardcoded value.

### Added
- `PackagesDialog(Frame, Python3RestClient)` constructor and a Packages button on the Script Console toolbar.

## [3.6.4] - 2026-02-21
### Fixed
- Package install/uninstall replaced a fragile subprocess-code workaround with proper REST endpoint calls.
- Script rename/delete failed for names with spaces/special characters; added URL decoding in gateway handlers.
- Script Console theme switching now updates all components consistently.

## [3.6.3] - 2026-02-20
### Fixed
- PyPI install sent a malformed version string to pip; HTTP timeout raised to 5 minutes for large packages.
- Designer script/folder rename lacked an auth header, causing silent 403s.
- Project Browser's script tree collapsed every 30 seconds during auto-refresh; now diffs signatures before rebuilding.
- Dark theme reset to white on window creation due to a stray `updateComponentTreeUI` call.

### Added
- Light/dark theme toggle button on the Script Console, persisted across sessions.

## [3.6.2] - 2026-02-20
### Fixed
- Script Console window had a white JFrame background under the dark theme; split-orientation toggle button was broken.

### Added
- Package install now falls back to direct PyPI download when a package isn't in the bundled catalogue.

### Changed
- Removed the legacy "Python 3 IDE" menu entry; Script Console is now the single Designer entry point.

## [3.6.1] - 2026-02-20
### Fixed
- Reverted a FlatLaf wrapping change that prevented the IDE and Script Console windows from opening.
- CSRF token validation failures on pool-size and package install fixed by generating the CSRF token before the API token.
- Packages catalog parsing error from a map-vs-array response mismatch.

### Added
- Full-width heading bar; logs pause/resume and a default module-name filter.

## [3.5.4] - 2026-02-20
### Fixed
- Designer REST client authentication used the CSRF UUID as the Bearer token instead of the HMAC API token, breaking Script Console and Project Browser connectivity.
- Pool size control now surfaces HTTP error codes instead of always returning 200.

### Changed
- Script Console UI given thinner scrollbars, softer borders and increased padding.

## [3.5.3] - 2026-02-20
### Fixed
- Script Console crashed with a NullPointerException on theme apply (missing null checks for `JTextPane`-based fields).
- Designer Project Browser lost access after prior auth changes; Bearer tokens are now accepted.

### Changed
- Folder creation now persists a placeholder script on the Gateway so folders survive a refresh; nested folder creation added.

## [3.5.2] - 2026-02-20
### Fixed
- CSRF token validation broke the IDE, package install and pool resize; session endpoint now accepts the web-UI client ID.
- CSRF token expiry extended to match the 8-hour session token.
- PyPI metadata route was missing its `:name` path parameter.
- Pool health status and `/health` endpoint status field were missing.

### Changed
- All REST endpoints now require Gateway login; logs rewritten to read from the SQLite `system_logs.idb` (works in Docker, unlike `wrapper.log`).

## [3.5.1] - 2026-02-20
### Fixed
- Designer REST client blocked on auth-token failure, breaking Project Browser and Script Console; `ensureValidToken()` is now non-throwing.

### Changed
- Script Console redesigned to match the Web GUI with a merged output/error panel; split-orientation toggle added to both Designer and Web IDE.

## [3.5.0] - 2026-02-20
### Added
- Logs tab with level filtering, search, pagination and auto-refresh; Save As button; inline pool-size control; expanded PyPI metadata search.

### Changed
- Save button now auto-saves without prompting when a script is loaded.
- CPU/RAM metrics fixed to use `OperatingSystemMXBean`/`MemoryMXBean` instead of inaccurate execution-ratio/heap-only calculations.

### Removed
- Circuit Breaker and Active Alerts panels removed from Diagnostics (not useful data).

## [3.4.0] - 2026-02-20
### Added
- "Python 3 Scripts" top-level node in the Designer's native Project Browser: browse, create, rename, delete and open scripts with context menus, auto-refresh and offline handling.

## [3.3.0] - 2026-02-19
### Added
- New lightweight Designer Script Console (RSyntaxTextArea editor, theme toggle, version selector, load/save, output/error tabs, keyboard shortcuts).
- Full-text PyPI keyword search from the Gateway Web UI Packages tab.

### Fixed
- Status bar layout bled under the sidebar; CPU/RAM metrics showed zero due to a field-name mismatch.

### Removed
- Non-functional Terminal tab and its xterm dependencies removed from the Gateway Web UI.

## [3.1.0] - 2026-02-11
### Added
- Multi-version Python management: install/uninstall/manage Python 3.9–3.13 from the Designer IDE, with per-version process pools and a version selector in the toolbar.

### Changed
- Repository renamed from `ignition-module-python3-java` to `ignition-module-python3`; GitHub org references updated to `Gaskony-Ignition`.

## [3.0.0] - 2025-11-24
### Changed
- Milestone release marking production maturity; no functional changes over v2.15.10.

## [2.15.10] - 2025-11-21
### Fixed
- Package operations failed with "No such file or directory: 'pip3'"; switched to `sys.executable -m pip` for portability.
- Drag-and-drop of a script onto a folder replaced the folder instead of moving into it.
- Script signature verification is now optional (`ignition.python3.enforce.signatures`, default false) so old/invalid signatures don't block loading.

## [2.15.9] - 2025-11-21
### Fixed
- Dead `execute_shell` handler in `python_bridge.py` now returns a proper error.
- Memory leaks in CSRF token map, rate-limiter map and the static timeout executor thread pool.
- Timing-attack vulnerability in `secureEquals()` (removed early exit on length mismatch).

### Changed
- Bumped `commons-compress` to 1.27.1 (CVE-2024-25710, CVE-2024-26308) and `slf4j` to 2.0.16; removed `mockito-inline`.

## [2.15.8] - 2025-11-19
### Removed
- Recent Scripts folder feature removed entirely, along with `RecentScriptsManager`.

## [2.15.7] - 2025-11-18
### Fixed
- Phantom "Recent" folder creation caused by an unnecessary tree refresh on script load.

## [2.15.6] - 2025-11-17
### Fixed
- Recent-folder and metadata-panel display issues; improved folder navigation stability.

## [2.15.4] - 2025-11-16
### Fixed
- Recent-folder persistence issue; script name was not visible in the UI.

## [2.15.3] - 2025-11-15
### Fixed
- Phantom Recent-folder creation; context-menu actions no longer act on virtual folders.

## [2.15.2] - 2025-10-30
### Changed
- Reorganised Packages dialog into a two-column layout for better usability.

## [2.15.1] - 2025-10-29
### Fixed
- Installed-packages table rendering issue fixed with a proper `TableCellRenderer`/editor; experimental warning banner removed.

## [2.15.0] - 2025-10-29
### Added
- Scrollable PyPI search results; functional installed-packages table with uninstall support.

## [2.12.0] - 2025-10-28
### Added
- Virtual environment (venv) support with automatic detection and `VIRTUAL_ENV` propagation to Python subprocesses.

## [2.11.3] - 2025-10-28
### Fixed
- Emoji button icons rendered as rectangles on some platforms; replaced with Unicode symbols.

## [2.11.2] - 2025-10-28
### Fixed
- Settings dialog layout and button truncation; Packages dialog scrolling scoped to just the table; button/connection-status icons rendered as rectangles.

### Changed
- Script creation now requires metadata input before the script is created.

## [2.11.1] - 2025-10-28
### Added
- Smoke tests for all 7 manager classes (184 tests total).

## [2.11.0] - 2025-10-28
### Added
- Extracted 7 manager classes (`AutoSaveManager`, `SearchManager`, `ScriptImportExportManager`, `ExecutionManager`, `KeyboardShortcutsManager`, `ScriptTransferManager`, `CommandPaletteManager`) via dependency injection.

### Changed
- `Python3IDE.java` reduced from 4,390 to 3,727 lines.

## [2.10.0] - 2025-10-25
### Changed
- Converted 8 data classes to Java 17 records for immutability and reduced boilerplate.

## [2.9.0] - 2025-10-22
### Security
- Critical security fixes; enhanced input validation and sanitisation.

### Changed
- Batch-updated dependencies to latest secure versions.

## [2.8.0] - 2025-10-20
### Added
- Command Palette (Ctrl+Shift+P); Recent Scripts quick access; enhanced button hierarchy; collapsible sidebar (Ctrl+B); inline AST-based syntax error markers; smart auto-save every 30 seconds.

## [2.7.0] - 2025-10-18
### Added
- Settings dialog with theme/font controls; Info dialog; Packages dialog; Web UI theme matching.

### Fixed
- Dialog theming consistency and font-size persistence across sessions.

## [2.6.0] - 2025-10-17
### Added
- AST-based Python syntax validation; Designer IDE `DESIGNER_ADMIN` mode integration.

### Security
- Role-based access control checks added before code execution.

## [2.5.26] - 2025-10-16
### Fixed
- `RTextScrollPane` gutter border colour issue; reverted the v2.5.25 change that caused a visual regression.

## [2.5.25] - 2025-10-16
### Fixed
- Attempted fix for white-rectangle UI artifacts; introduced a gutter-border regression (fixed in 2.5.26).

## [2.5.22-2.5.24] - 2025-10-15
### Fixed
- Focus-border and editor-border visual artifacts; tab repositioning.

## [2.5.21] - 2025-10-14
### Added
- Execution mode tabs (Code / Terminal).

### Fixed
- CPU-percentage display accuracy.

## [2.5.20] - 2025-10-14
### Fixed
- RAM/CPU data parsing from process statistics; `RTextScrollPane` white-rectangle artifact.

## [2.5.19] - 2025-10-13
### Added
- RAM and CPU metrics in the diagnostics panel.

## [2.5.18] - 2025-10-13
### Fixed
- Tab-switching behaviour; removed `TitledBorder` usage for consistency.

## [2.5.17] - 2025-10-13
### Added
- Custom tab component with zero-gap borders.

## [2.5.10-2.5.16] - 2025-10-12 to 2025-10-13
### Fixed
- Various white-line/border artifacts and component spacing/theme-consistency issues.

## [2.5.8-2.5.9] - 2025-10-11
### Added
- Interactive shell mode (Python REPL) with command history.

## [2.5.0-2.5.7] - 2025-10-10
### Added
- Shell Command Mode for terminal commands with pip integration.

## [2.0.15] - 2024-12-20
### Fixed
- Theme system fixes; Python version detection rebuilt.

## [2.0.14] - 2024-12-19
### Added
- Enhanced logging for debugging; file-chooser theme consistency.

## [2.0.13] - 2024-12-18
### Removed
- Experimental v2 code path removed and consolidated into the main implementation.

## [2.0.12] - 2024-12-17
### Added
- `DarkDialog` base class for theme-aware dialogs throughout the IDE.

## [2.0.0-2.0.11] - 2024-12-01 to 2024-12-16
### Changed
- Complete architecture refactor from the v1.x monolith: main class reduced from 2,676 to 490 lines, split into managers, UI panels and orchestration.

## [1.17.2] - 2024-11-30
### Deprecated
- Final v1.x release before the v2.0.0 refactor.

---

## Earlier Versions

For version history prior to v1.17.2, see git commit history:
```bash
git log --oneline --all --before="2024-11-30"
```

---

## Version Numbering Guide

**MAJOR.MINOR.PATCH** (Semantic Versioning)

- **MAJOR** (x.0.0): Breaking changes, major new features, architectural changes
- **MINOR** (1.x.0): New features, significant fixes, scope changes, API additions
- **PATCH** (1.0.x): Bug fixes, documentation updates, minor tweaks

---

## Links

- **Repository:** https://github.com/Gaskony-Ignition/ignition-module-python3
- **Documentation:** [python3-integration/docs/](python3-integration/docs/)
- **Architecture:** [python3-integration/docs/V2_ARCHITECTURE_GUIDE.md](python3-integration/docs/V2_ARCHITECTURE_GUIDE.md)
- **Testing:** [python3-integration/docs/TESTING_GUIDE.md](python3-integration/docs/TESTING_GUIDE.md)
