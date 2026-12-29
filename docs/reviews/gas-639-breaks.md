# GAS-639: expected-red breaks

Break the line, see the named test fail, restore. Line numbers are of the files at the commit that holds this table. A
bare number is a line of `gateway/src/main/java/com/gaskony/python3/gateway/Python3ScriptRepository.java`; `Exec` is
`Python3Executor.java` and `Packages` is `Python3PackageManager.java` in the same folder; `bridge` is
`gateway/src/main/resources/python_bridge.py`. Result: `red` with where it ran, or `not run`.

## Unit

| Test | Break | Result |
| --- | --- | --- |
| `ScriptSaveCollisionTest`: two creates | 718: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: two editors, same version | 792: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: names differing by case | 233: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: a save into the folder a delete is emptying | 1083: drop `synchronized` | not run |
| `ScriptsFolderSwapTest.aSaveDuringATwoRenameSwapMakesNoStrayTarget` | delete 1290-1292 | not run |
| `theRootRenamedAwayAfterTheFolderStepIsRefusedClearly` | delete 415-417 | not run |
| `theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas` | 348: `boolean undone = true;` | not run |
| `aFullSwapDuringTheWritesIsRefusedAndLeavesNothing` | delete 336-339 | not run |
| `aSwapToAFolderHoldingTheSameScriptIsRefused` | 336: drop the `!folder.isAt(...)` clause | not run |
| `aFullSwapAfterAMoveIsRefusedNotReturnedAsNull` | delete 381-384 | not run |
| `aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees` | delete 440-442 | not run |
| `withNoFileKeyASwapIsToldByTheCreationTime` | 528: `return k;` | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete 640-649 | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete 610 | not run |
| `aFileTheSaveCannotOpenIsSaidToBeNeverWritten` | delete 408-413 | not run |
| `aSidecarThatCannotBeReadIsSaidToBeNeverWritten` | delete 611 | not run |
| `aNewScriptsUndoIsSaidToRemoveItAgain` | 546: `" was removed again"` becomes `" was put back"` | not run |
| `aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten` | 555: `return "in an unknown state";` | not run |
| `aFileTheUndoCannotWriteThatHoldsItsOldContentIsSaidToBeAsItWas` | 558: `return "in an unknown state";` | not run |
| `aFailedCaseOnlyRenameKeepsTheOldSpellings` | 351: `String kept = "";` | not run |
| `aFailureRightAfterTheFolderRenameKeepsTheOldSpelling` | 351: `String kept = "";` | not run |
| `aNameThatCannotBeRenamedBackIsSaidToKeepItsNewSpelling` | delete 906 | not run |
| `aFailedSaveThatMergedTwoFoldersSaysTheyStayMerged` | delete 892 | not run |
| `aSaveWhoseUndoFailsSaysWhichFilesAreLeft` | 670: delete `left.add(...)` | not run |
| `aWriteBackThatFindsNothingIsNotCountedAsUndone` | 670: delete `left.add(...)` | not run |
| `withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged` | delete 394-399 | not run |
| `aMoveWhoseOldFolderWasRemovedSaysSo` | delete 433-436 | not run |
| `aMoveWhoseOldFolderCannotBeRemovedStands` | 456: replace the log line with `throw e;` | not run |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwn` | Exec 189: `root.resolve("0")` | not run |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwn` | Exec 283: delete the line | not run |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwn` | Exec 133: delete the line | not run |
| `ParserCacheTest.aReplacementProcessReusesItsSlotsFolderAndWhatIsInIt` | Exec 704: delete the line | not run |
| `ParserCacheTest.aCacheFolderThatCannotBeMadeDoesNotStopTheProcess` | Exec 192: `throw new java.io.UncheckedIOException(e);` | not run |
| `ParserCacheTest.aStartThatFailsLeavesNoProcessAndGivesItsSlotBack` | Exec 243: delete the line | not run |
| `ParserCacheTest.aStartThatFailsLeavesNoProcessAndGivesItsSlotBack` | Exec 206: delete the line | not run |
| `ParserCacheTest.removingTheCacheGoesPastWhatCannotBeDeleted` | Exec 172: `throw new java.io.UncheckedIOException(e);` | not run |
| `ParserCacheTest.theLongestCachePathFitsUnderTheDefaultWindowsInstall` | Exec 127: `"jedi-cache"` for `"jc"` | not run |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 434: `raise` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 430: `except EOFError as e:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 427: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 433: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `Python3PackageManagerTest.theCatalogueSizesAreThoseOfTheBundledWheels` | Packages 198: delete the line | not run |
| `Python3PackageManagerTest.theSizeOfAResourceInAJarIsItsOwn` | Packages 562: `return 0;` | not run |

The tests without a class named are in `ScriptsFolderSaveRaceTest`.

## Rig, `tests/package-catalog.test.js`

| Test | Break | Result |
| --- | --- | --- |
| wheels listed, bundled and versions | `packages.json`: jedi's wheel back to `0.19.2` | red: nigel-VM, `node --test` |
| no size is written down | `packages.json`: a `"sizeMb"` on a bundle | red: nigel-VM, `node --test` |

## Live, `tests/suites/scripts-faults.test.js`

| Test | Break | Result |
| --- | --- | --- |
| cannot read | 1402: `throw e;` | not run |
| cannot list | 374: `if (false)` | not run |
| second file cannot be written | 348: `boolean undone = true;` | not run |
| second file cannot be opened | delete 408-413 | not run |
| undo fails too | 670: delete `left.add(...)` | not run |
| old sidecar | 448: `new MovedException(` becomes `new IOException(` | not run |
| old folder | 456: replace the log line with `throw e;` | not run |

## Live, `tests/suites/completions-cache.test.js`

| Test | Break | Result |
| --- | --- | --- |
| a cache file cut short | bridge 434: `raise` | not run |

## Live, the other scripts suites

| Test | Break | Result |
| --- | --- | --- |
| scripts folder link | 1173: `Path real = scriptsPath;` | not run |
| linked folder at start | 1173: `Path real = scriptsPath;` | not run |
| scripts link re-pointed | 1199-1200: `return false;` | not run |
| link chains | 1199-1200: `return false;` | not run |
| link chains | 1175: `if (false)` | not run |
| save just after a re-point | 239: delete the line | not run |
| dangling or looping | 240: delete the line | not run |
| save into a linked folder | 293: delete the line | not run |
| swapped or replaced | 1200: drop the `rootFileKey` comparison | not run |
| swapped or replaced | 1293: delete the line | not run |
| dangling link at start | 187-189: always `throw e;` | not run |
| legacy `index.json` migration | 1563: `String folder = normalizeFolder(s.getFolderPath());` | not run |
| case-insensitive migration | 1563: `String folder = normalizeFolder(s.getFolderPath());` | not run |
