# GAS-639: expected-red breaks

Break the line, see the named test fail, restore. Line numbers are of the files at the commit that holds this table. A
bare number is a line of `gateway/src/main/java/com/gaskony/python3/gateway/Python3ScriptRepository.java` (Repo).

## Unit

| Test | Break |
| --- | --- |
| `ScriptSaveCollisionTest`: two creates | 709: drop `synchronized` |
| `ScriptSaveCollisionTest`: two editors, same version | 783: drop `synchronized` |
| `ScriptSaveCollisionTest`: names differing by case | 233: drop `synchronized` |
| `ScriptSaveCollisionTest`: a save into the folder a delete is emptying | 1046: drop `synchronized` |
| `ScriptsFolderSwapTest.aSaveDuringATwoRenameSwapMakesNoStrayTarget` | delete 1253-1255 |
| `theRootRenamedAwayAfterTheFolderStepIsRefusedClearly` | delete 377-379 |
| `theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas` | 346: `boolean undone = true;` |
| `aFullSwapDuringTheWritesIsRefusedAndLeavesNothing` | delete 334-337 |
| `aSwapToAFolderHoldingTheSameScriptIsRefused` | 334: drop the `!folder.isAt(...)` clause |
| `aFullSwapAfterAMoveIsRefusedNotReturnedAsNull` | delete 402-405 |
| `aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees` | delete 431-433 |
| `withNoFileKeyASwapIsToldByTheCreationTime` | 519: `return k;` |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete 631-640 |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete 601 |
| `aFileTheSaveCannotOpenIsSaidToBeNeverWritten` | delete 370-375 |
| `aSidecarThatCannotBeReadIsSaidToBeNeverWritten` | delete 602 |
| `aNewScriptsUndoIsSaidToRemoveItAgain` | 537: `" was removed again"` becomes `" was put back"` |
| `aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten` | 546: `return "in an unknown state";` |
| `aFileTheUndoCannotWriteThatHoldsItsOldContentIsSaidToBeAsItWas` | 549: `return "in an unknown state";` |
| `aFailedCaseOnlyRenameKeepsTheOldSpellings` | delete 350 |
| `aSaveWhoseUndoFailsSaysWhichFilesAreLeft` | 661: delete `left.add(...)` |
| `aWriteBackThatFindsNothingIsNotCountedAsUndone` | 661: delete `left.add(...)` |
| `withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged` | delete 356-361 |
| `aMoveWhoseOldFolderWasRemovedSaysSo` | delete 424-427 |
| `aMoveWhoseOldFolderCannotBeRemovedStands` | 447: replace the log line with `throw e;` |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwnAndRemovesIt` | `Python3Executor.java` 193: delete the line |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwnAndRemovesIt` | `Python3Executor.java` 613: delete the line |
| `ParserCacheTest.eachProcessHasACacheFolderOfItsOwnAndRemovesIt` | `Python3Executor.java` 117: delete the line |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | `python_bridge.py` 433: `raise` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | `python_bridge.py` 427: `pass` |

The tests without a class named are in `ScriptsFolderSaveRaceTest`.

## Live, `tests/suites/scripts-faults.test.js`

| Test | Break |
| --- | --- |
| cannot read | 1365: `throw e;` |
| cannot list | 395: `if (false)` |
| second file cannot be written | 346: `boolean undone = true;` |
| second file cannot be opened | delete 370-375 |
| undo fails too | 661: delete `left.add(...)` |
| old sidecar | 439: `new MovedException(` becomes `new IOException(` |
| old folder | 447: replace the log line with `throw e;` |

## Live, `tests/suites/completions-cache.test.js`

| Test | Break |
| --- | --- |
| a cache file cut short | `python_bridge.py` 433: `raise` |

## Live, the other scripts suites

| Test | Break |
| --- | --- |
| scripts folder link | 1136: `Path real = scriptsPath;` |
| linked folder at start | 1136: `Path real = scriptsPath;` |
| scripts link re-pointed | 1162-1163: `return false;` |
| link chains | 1162-1163: `return false;` |
| link chains | 1138: `if (false)` |
| save just after a re-point | 239: delete the line |
| dangling or looping | 240: delete the line |
| save into a linked folder | 293: delete the line |
| swapped or replaced | 1163: drop the `rootFileKey` comparison |
| swapped or replaced | 1256: delete the line |
| dangling link at start | 187-189: always `throw e;` |
| legacy `index.json` migration | 1526: `String folder = normalizeFolder(s.getFolderPath());` |
| case-insensitive migration | 1526: `String folder = normalizeFolder(s.getFolderPath());` |
