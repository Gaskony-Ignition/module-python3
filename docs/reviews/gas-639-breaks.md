# GAS-639: expected-red breaks

Break the line, see the named test fail, restore. Line numbers are of
`gateway/src/main/java/com/gaskony/python3/gateway/Python3ScriptRepository.java` at 5.0.2. They were taken by reading the
code; none has been run. This replaces the tables in the messages of commits `e58227c` and `3683bb6`.

## Unit

| Test | Break |
| --- | --- |
| `ScriptSaveCollisionTest`: two creates | 689: drop `synchronized` |
| `ScriptSaveCollisionTest`: two editors, same version | 763: drop `synchronized` |
| `ScriptSaveCollisionTest`: names differing by case | 232: drop `synchronized` |
| `ScriptsFolderSwapTest.aSaveDuringATwoRenameSwapMakesNoStrayTarget` | delete 1214-1216 |
| `theRootRenamedAwayAfterTheFolderStepIsRefusedClearly` | delete 367-369 |
| `theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas` | 345: `boolean undone = true;` |
| `aFullSwapDuringTheWritesIsRefusedAndLeavesNothing` | delete 332-335 |
| `aSwapToAFolderHoldingTheSameScriptIsRefused` | 332: drop the `!folder.isAt(...)` clause |
| `aFullSwapAfterAMoveIsRefusedNotReturnedAsNull` | delete 392-395 |
| `aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees` | delete 421-423 |
| `withNoFileKeyASwapIsToldByTheCreationTime` | 507: `return k;` |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete 611-620, or line 582 |
| `aFileTheSaveCannotOpenIsSaidToBeNeverWritten` | delete 361-365 |
| `aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten` | 527: `return "in an unknown state";` |
| `aSaveWhoseUndoFailsSaysWhichFilesAreLeft`, `aWriteBackThatFindsNothingIsNotCountedAsUndone` | 641: delete `left.add(...)` |
| `withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged` | delete 347-352 |
| `aMoveWhoseOldFolderWasRemovedSaysSo` | delete 414-417 |
| `aMoveWhoseOldFolderCannotBeRemovedStands` | 437: replace the log line with `throw e;` |

The tests without a class named are in `ScriptsFolderSaveRaceTest`.

## Live, `tests/suites/scripts-faults.test.js`

| Test | Break |
| --- | --- |
| cannot read | 1326: `throw e;` |
| cannot list | 385: `if (false)` |
| second file cannot be written | 345: `boolean undone = true;` |
| second file cannot be opened | delete 361-365 |
| undo fails too | 641: delete `left.add(...)` |
| old sidecar | 429: `new MovedException(` becomes `new IOException(` |
| old folder | 437: replace the log line with `throw e;` |

## Live, the other scripts suites (line numbers as above)

| Test | Break |
| --- | --- |
| scripts folder link; linked folder at start | in `resolveRoot`: `Path real = scriptsPath;` |
| scripts link re-pointed; link chains | in `refreshScriptsDirectory` / `syncRoot`: return false (tick off); for chains also the `!a.isDirectory()` check in `resolveRoot` to `false` |
| save just after a re-point | 238: delete `syncRootAndIndex();` |
| dangling or looping | 239: delete `requireUsableRoot();` |
| save into a linked folder | delete `requireNoLinkedFolder(dir);` |
| swapped or replaced | drop the root file key comparison in `refreshScriptsDirectory`; delete 1217 |
| dangling link at start | in the constructor: always rethrow |
| legacy `index.json` migration; case-insensitive migration | in the migration: `String folder = normalizeFolder(s.getFolderPath());` without `spellingOnDisk` |
