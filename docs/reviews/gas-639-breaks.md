# GAS-639: expected-red breaks

Break the line, see the named test fail, restore. Line numbers are of the files at the commit that holds this table. A
bare number is a line of `gateway/src/main/java/com/gaskony/python3/gateway/Python3ScriptRepository.java`; `Exec` is
`Python3Executor.java`, `Packages` is `Python3PackageManager.java` and `Hook` is `GatewayHook.java` in the same folder;
`bridge` is `gateway/src/main/resources/python_bridge.py`. Result: `red` with where it ran, or `not run`.

## Unit

| Test | Break | Result |
| --- | --- | --- |
| `ScriptSaveCollisionTest`: two creates | 727: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: two editors, same version | 801: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: names differing by case | 233: drop `synchronized` | not run |
| `ScriptSaveCollisionTest`: a save into the folder a delete is emptying | 1110: drop `synchronized` | not run |
| `ScriptsFolderSwapTest.aSaveDuringATwoRenameSwapMakesNoStrayTarget` | delete 1317-1319 | not run |
| `theRootRenamedAwayAfterTheFolderStepIsRefusedClearly` | delete 424-426 | not run |
| `theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas` | 349: `boolean undone = true;` | not run |
| `aFullSwapDuringTheWritesIsRefusedAndLeavesNothing` | delete 337-340 | not run |
| `aSwapToAFolderHoldingTheSameScriptIsRefused` | 337: drop the `!folder.isAt(...)` clause | not run |
| `aFullSwapAfterAMoveIsRefusedNotReturnedAsNull` | delete 390-393 | not run |
| `aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees` | delete 449-451 | not run |
| `withNoFileKeyASwapIsToldByTheCreationTime` | 537: `return k;` | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete 649-658 | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete 619 | not run |
| `aFileTheSaveCannotOpenIsSaidToBeNeverWritten` | delete 417-422 | not run |
| `aSidecarThatCannotBeReadIsSaidToBeNeverWritten` | delete 620 | not run |
| `aNewScriptsUndoIsSaidToRemoveItAgain` | 555: `" was removed again"` becomes `" was put back"` | not run |
| `aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten` | 564: `return "in an unknown state";` | not run |
| `aFileTheUndoCannotWriteThatHoldsItsOldContentIsSaidToBeAsItWas` | 567: `return "in an unknown state";` | not run |
| `aFailedCaseOnlyRenameKeepsTheOldSpellings` | 352-353: `String kept = "";` | not run |
| `aFailureRightAfterTheFolderRenameKeepsTheOldSpelling` | 352-353: `String kept = "";` | not run |
| `aNameThatCannotBeRenamedBackIsSaidToKeepItsNewSpelling` | delete 924 | not run |
| `aFailedSaveThatMergedTwoFoldersSaysTheyStayMerged` | delete 910 | not run |
| `aFolderRenameThatFailsHalfwayLeavesNoTemporaryName` | 884: `done.add(new CaseRename(from, from, false));` | not run |
| `aMergeThatStopsPartwayIsPutBack` | delete 1001 | not run |
| `aMergeThatStopsPartwayIsPutBack` | 348: `IOException \| IllegalStateException e` | not run |
| `aTreeSwappedAfterTheFolderRenameIsNotRenamedIn` | 352: drop the `renamedUnder.equals(identityOf(root))` clause | not run |
| `aSaveWhoseUndoFailsSaysWhichFilesAreLeft` | 679: delete `left.add(...)` | not run |
| `aWriteBackThatFindsNothingIsNotCountedAsUndone` | 679: delete `left.add(...)` | not run |
| `withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged` | delete 403-408 | not run |
| `aMoveWhoseOldFolderWasRemovedSaysSo` | delete 442-445 | not run |
| `aMoveWhoseOldFolderCannotBeRemovedStands` | 465: replace the log line with `throw e;` | not run |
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
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 86: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 87: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 484: `raise` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 709: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 477: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `GatewayHookStopPoolsTest.stoppingShutsThePoolsAndRemovesTheirCacheForGood` | Hook 474: delete the line | not run |
| `GatewayHookStopPoolsTest.stoppingShutsThePoolsAndRemovesTheirCacheForGood` | Exec 142: delete the line | not run |
| `GatewayHookStopPoolsTest.aPoolFinishedAfterTheStopIsShutDownAndNotUsed` | Hook 448: delete the line | not run |
| `Python3PackageManagerTest.theCatalogueSizesAreThoseOfTheBundledWheels` | Packages 199: pass `java.util.List.of()` for `entry.getValue().pipPackages` | not run |
| `Python3PackageManagerTest.aBundleWhoseSizeCannotBeReadStaysInTheCatalogueWithNone` | Packages 200: `catch (IOException e)` | not run |
| `Python3PackageManagerTest.anArmMachineUsesOnlyThePurePythonWheels` | Packages 558: `return wheels;` | not run |
| `Python3PackageManagerTest.theSizeOfAResourceInAJarIsItsOwn` | Packages 583: `return 0;` | not run |

The tests without a class named are in `ScriptsFolderSaveRaceTest`.

## Rig, `tests/package-catalog.test.js`

| Test | Break | Result |
| --- | --- | --- |
| wheels listed, bundled and versions | `packages.json`: jedi's wheel back to `0.19.2` | red: nigel-VM, `node --test` |
| no size is written down | `packages.json`: a `"sizeMb"` on a bundle | red: nigel-VM, `node --test` |

## Live, `tests/suites/scripts-faults.test.js`

| Test | Break | Result |
| --- | --- | --- |
| cannot read | 1429: `throw e;` | not run |
| cannot list | 383: `if (false)` | not run |
| second file cannot be written | 349: `boolean undone = true;` | not run |
| second file cannot be opened | delete 417-422 | not run |
| undo fails too | 679: delete `left.add(...)` | not run |
| old sidecar | 457: `new MovedException(` becomes `new IOException(` | not run |
| old folder | 465: replace the log line with `throw e;` | not run |

## Live, `tests/suites/completions-cache.test.js`

| Test | Break | Result |
| --- | --- | --- |
| a cache file cut short | bridge 87 and 484: `pass` and `raise` | not run |

## Live, the other scripts suites

| Test | Break | Result |
| --- | --- | --- |
| scripts folder link | 1200: `Path real = scriptsPath;` | not run |
| linked folder at start | 1200: `Path real = scriptsPath;` | not run |
| scripts link re-pointed | 1226-1227: `return false;` | not run |
| link chains | 1226-1227: `return false;` | not run |
| link chains | 1202: `if (false)` | not run |
| save just after a re-point | 239: delete the line | not run |
| dangling or looping | 240: delete the line | not run |
| save into a linked folder | 293: delete the line | not run |
| swapped or replaced | 1227: drop the `rootFileKey` comparison | not run |
| swapped or replaced | 1320: delete the line | not run |
| dangling link at start | 187-189: always `throw e;` | not run |
| legacy `index.json` migration | 1590: `String folder = normalizeFolder(s.getFolderPath());` | not run |
| case-insensitive migration | 1590: `String folder = normalizeFolder(s.getFolderPath());` | not run |
