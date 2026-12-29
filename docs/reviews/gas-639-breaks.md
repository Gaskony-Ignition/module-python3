# GAS-639: expected-red breaks

Break the line, see the named test fail, restore. Line numbers are of the files at the commit that holds this table. A
bare number is a line of `gateway/src/main/java/com/gaskony/python3/gateway/Python3ScriptRepository.java`; `Pinned` is
`PinnedFolder.java`, `Exec` is `Python3Executor.java`, `Packages` is `Python3PackageManager.java` and `Hook` is
`GatewayHook.java` in the same folder;
`bridge` is `gateway/src/main/resources/python_bridge.py`. Result: `red` with where it ran, or `not run`.

## Unit

| Test | Break | Result |
| --- | --- | --- |
| `ScriptSaveCollisionTest`: two creates | 523: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: two editors, same version | 597: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: names differing by case | 230: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: a save into the folder a delete is emptying | 908: drop `synchronized` | not run |
| `ScriptsFolderSwapTest.aSaveDuringATwoRenameSwapMakesNoStrayTarget` | delete 1115-1117 | not run |
| `theRootRenamedAwayAfterTheFolderStepIsRefusedClearly` | delete 426-428 | not run |
| `theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas` | 346: `boolean undone = true;` | not run |
| `aFullSwapDuringTheWritesIsRefusedAndLeavesNothing` | delete 334-337 | not run |
| `aSwapToAFolderHoldingTheSameScriptIsRefused` | 334: drop the `!folder.isAt(...)` clause | not run |
| `aFullSwapAfterAMoveIsRefusedNotReturnedAsNull` | delete 392-395 | not run |
| `aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees` | delete 451-453 | not run |
| `withNoFileKeyASwapIsToldByTheCreationTime` | Pinned 69: `return k;` | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete Pinned 181-190 | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete Pinned 151 | not run |
| `aFileTheSaveCannotOpenIsSaidToBeNeverWritten` | delete 419-424 | not run |
| `aSidecarThatCannotBeReadIsSaidToBeNeverWritten` | delete Pinned 152 | not run |
| `aNewScriptsUndoIsSaidToRemoveItAgain` | Pinned 87: `" was removed again"` becomes `" was put back"` | not run |
| `aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten` | Pinned 96: `return "in an unknown state";` | not run |
| `aFileTheUndoCannotWriteThatHoldsItsOldContentIsSaidToBeAsItWas` | Pinned 99: `return "in an unknown state";` | not run |
| `aFailedCaseOnlyRenameKeepsTheOldSpellings` | 349-350: `String kept = "";` | not run |
| `aFailureRightAfterTheFolderRenameKeepsTheOldSpelling` | 349-350: `String kept = "";` | not run |
| `aNameThatCannotBeRenamedBackIsSaidToKeepItsNewSpelling` | delete 721-722 | not run |
| `aFailedSaveThatMergedTwoFoldersSaysTheyStayMerged` | delete 706 | not run |
| `aFolderRenameThatFailsHalfwayLeavesNoTemporaryName` | 680: `done.add(new CaseRename(from, from, false));` | not run |
| `aMergeThatStopsPartwayIsPutBack` | delete 799 | not run |
| `aMergeThatStopsPartwayIsPutBack` | 345: `IOException \| IllegalStateException e` | not run |
| `aTreeSwappedAfterTheFolderRenameIsNotRenamedIn` | 349: drop the `renamedUnder.equals(identityOf(root))` clause | not run |
| `aSaveWhoseUndoFailsSaysWhichFilesAreLeft` | Pinned 211: delete `left.add(...)` | not run |
| `aWriteBackThatFindsNothingIsNotCountedAsUndone` | Pinned 211: delete `left.add(...)` | not run |
| `withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged` | delete 405-410 | not run |
| `aMoveWhoseOldFolderWasRemovedSaysSo` | delete 444-447 | not run |
| `aMoveWhoseOldFolderCannotBeRemovedStands` | 468: replace the log line with `throw e;` | not run |
| `aRuntimeThrowWhileRemovingTheOldFolderKeepsTheNewCopy` | 471: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowAfterAMoveSaysItMoved` | 377: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowWhoseUndoFailsSaysWhichFilesAreLeft` | 354: drop `\|\| !undone` | red: nigel-VM, JUnit launcher |
| `anEntryThatCannotBeMovedBackIsNamedWithItsFolders` | 721: `false` for `now.equals(was)` | red: nigel-VM, JUnit launcher |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwn` | Exec 196: `root.resolve("0")` | not run |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwn` | Exec 309: delete the line | not run |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwn` | Exec 133: delete the line | not run |
| `ParserCacheTest.aReplacementProcessReusesItsSlotsFolderAndWhatIsInIt` | Exec 730: delete the line | not run |
| `ParserCacheTest.aCacheFolderThatCannotBeMadeDoesNotStopTheProcess` | Exec 199: `throw new java.io.UncheckedIOException(e);` | not run |
| `ParserCacheTest.aStartThatFailsLeavesNoProcessAndGivesItsSlotBack` | Exec 269: delete the line | not run |
| `ParserCacheTest.aStartThatFailsLeavesNoProcessAndGivesItsSlotBack` | Exec 233: delete the line | not run |
| `ParserCacheTest.aKilledProcessIsWaitedForBeforeItsSlotIsFreed` | Exec 234-238: delete the `try` block | not run |
| `ParserCacheTest.aProcessThatOutlivesTheWaitKeepsItsSlotUntilItExits` | Exec 240: `then.run();` | not run |
| `ParserCacheTest.removingTheCacheGoesPastWhatCannotBeDeleted` | Exec 178: `throw new java.io.UncheckedIOException(e);` | not run |
| `ParserCacheTest.theLongestCachePathFitsUnderTheDefaultWindowsInstall` | Exec 127: `"jedi-cache"` for `"jc"` | not run |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 99: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 100: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 504: `raise` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 729: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 497: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 69: `if False:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 90: `except Exception as e:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 55: drop `UnicodeDecodeError` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 104: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 114: `if True:` | red: nigel-VM, `bridge_cache_check.py` |
| `GatewayHookStopPoolsTest.stoppingShutsThePoolsAndRemovesTheirCacheForGood` | Hook 476: delete the line | not run |
| `GatewayHookStopPoolsTest.stoppingShutsThePoolsAndRemovesTheirCacheForGood` | Exec 142: delete the line | not run |
| `GatewayHookStopPoolsTest.aPoolFinishedAfterTheStopIsShutDownAndNotUsed` | Hook 450: delete the line | not run |
| `GatewayHookStopPoolsTest.aStopDuringStartUpIsNotLoggedAsAFailure` | Hook 239-240: `throw new IllegalStateException("stopped");` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.theCatalogueSizesAreThoseOfTheBundledWheels` | Packages 199: pass `java.util.List.of()` for `entry.getValue().pipPackages` | not run |
| `Python3PackageManagerTest.aBundleWhoseSizeCannotBeReadStaysInTheCatalogueWithNone` | Packages 200: `catch (IOException e)` | not run |
| `Python3PackageManagerTest.onlyAnX64PythonOfTheSameSystemTakesTheCompiledWheels` | Packages 574: `if (folder != null) {` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.anArmPythonInstallsThePureWheelsAndTheRestFromPyPI` | Packages 306: `listBundledWheels(platform)` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.anArmPythonInstallsThePureWheelsAndTheRestFromPyPI` | Packages 570: `"linux-x86_64"` for `pythonPlatform()` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.anOfflineArmInstallLeavesNothingInstalled` | Packages 316: install the bundled wheels before this loop | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.whatABundleInstalledBeforeItFailedIsRecorded` | Packages 367: delete the line | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.theSizeOfAResourceInAJarIsItsOwn` | Packages 631: `return 0;` | not run |

The tests without a class named are in `ScriptsFolderSaveRaceTest`.

## Rig, `tests/package-catalog.test.js`

| Test | Break | Result |
| --- | --- | --- |
| wheels listed, bundled and versions | `packages.json`: jedi's wheel back to `0.19.2` | red: nigel-VM, `node --test` |
| no size is written down | `packages.json`: a `"sizeMb"` on a bundle | red: nigel-VM, `node --test` |

## Live, `tests/suites/scripts-faults.test.js`

| Test | Break | Result |
| --- | --- | --- |
| cannot read | 1227: `throw e;` | not run |
| cannot list | 385: `if (false)` | not run |
| second file cannot be written | 346: `boolean undone = true;` | not run |
| second file cannot be opened | delete 419-424 | not run |
| undo fails too | Pinned 211: delete `left.add(...)` | not run |
| old sidecar | 460: `new MovedException(` becomes `new IOException(` | not run |
| old folder | 468: replace the log line with `throw e;` | not run |

## Live, `tests/suites/completions-cache.test.js`

| Test | Break | Result |
| --- | --- | --- |
| a cache file cut short | bridge 100 and 504: `pass` and `raise` | not run |

## Live, the other scripts suites

| Test | Break | Result |
| --- | --- | --- |
| scripts folder link | 998: `Path real = scriptsPath;` | not run |
| linked folder at start | 998: `Path real = scriptsPath;` | not run |
| scripts link re-pointed | 1024-1025: `return false;` | not run |
| link chains | 1024-1025: `return false;` | not run |
| link chains | 1000: `if (false)` | not run |
| save just after a re-point | 236: delete the line | not run |
| dangling or looping | 237: delete the line | not run |
| save into a linked folder | 290: delete the line | not run |
| swapped or replaced | 1025: drop the `rootFileKey` comparison | not run |
| swapped or replaced | 1118: delete the line | not run |
| dangling link at start | 184-186: always `throw e;` | not run |
| legacy `index.json` migration | 1388: `String folder = normalizeFolder(s.getFolderPath());` | not run |
| case-insensitive migration | 1388: `String folder = normalizeFolder(s.getFolderPath());` | not run |
