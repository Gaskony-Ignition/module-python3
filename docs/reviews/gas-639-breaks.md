# GAS-639: expected-red breaks

Break the line, see the named test fail, restore. Line numbers are of the files at the commit that holds this table. A
bare number is a line of `gateway/src/main/java/com/gaskony/python3/gateway/Python3ScriptRepository.java`; `Pinned` is
`PinnedFolder.java`, `Exec` is `Python3Executor.java`, `Packages` is `Python3PackageManager.java` and `Hook` is
`GatewayHook.java` in the same folder;
`bridge` is `gateway/src/main/resources/python_bridge.py`. Result: `red` with where it ran, or `not run`.

## Unit

| Test | Break | Result |
| --- | --- | --- |
| `ScriptSaveCollisionTest`: two creates | 533: drop `synchronized` | red: run by the reviewer |
| `ScriptSaveCollisionTest`: two editors, same version | 607: drop `synchronized` | red: run by the reviewer |
| `ScriptSaveCollisionTest`: names differing by case | 230: drop `synchronized` | red: run by the reviewer |
| `ScriptSaveCollisionTest`: a save into the folder a delete is emptying | 926: drop `synchronized` | red: run by the reviewer |
| `ScriptsFolderSwapTest.aSaveDuringATwoRenameSwapMakesNoStrayTarget` | delete 1149-1151 | not run |
| `theRootRenamedAwayAfterTheFolderStepIsRefusedClearly` | delete 436-438 | not run |
| `theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas` | 346: `boolean undone = true;` | not run |
| `aFullSwapDuringTheWritesIsRefusedAndLeavesNothing` | delete 334-337 | not run |
| `aSwapToAFolderHoldingTheSameScriptIsRefused` | 334: drop the `!folder.isAt(...)` clause | not run |
| `aFullSwapAfterAMoveIsRefusedNotReturnedAsNull` | delete 392-395 | not run |
| `aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees` | delete 461-463 | not run |
| `withNoFileKeyASwapIsToldByTheCreationTime` | Pinned 78: `return k;` | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete Pinned 209-221 | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete Pinned 160 | not run |
| `aFileTheSaveCannotOpenIsSaidToBeNeverWritten` | delete 429-434 | not run |
| `aSidecarThatCannotBeReadIsSaidToBeNeverWritten` | delete Pinned 161 | not run |
| `aNewScriptsUndoIsSaidToRemoveItAgain` | Pinned 96: `" was removed again"` becomes `" was put back"` | not run |
| `aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten` | Pinned 105: `return "in an unknown state";` | not run |
| `aFileTheUndoCannotWriteThatHoldsItsOldContentIsSaidToBeAsItWas` | Pinned 108: `return "in an unknown state";` | not run |
| `aFailedCaseOnlyRenameKeepsTheOldSpellings` | 349-350: `String kept = "";` | not run |
| `aFailureRightAfterTheFolderRenameKeepsTheOldSpelling` | 349-350: `String kept = "";` | not run |
| `aNameThatCannotBeRenamedBackIsSaidToKeepItsNewSpelling` | delete 739-740 | not run |
| `aFailedSaveThatMergedTwoFoldersSaysTheyStayMerged` | delete 718 | not run |
| `aFolderRenameThatFailsHalfwayLeavesNoTemporaryName` | 692: `done.add(new CaseRename(from, from, false));` | not run |
| `aMergeThatStopsPartwayIsPutBack` | delete 817 | not run |
| `aMergeThatStopsPartwayIsPutBack` | 345: `IOException \| IllegalStateException e` | not run |
| `aTreeSwappedAfterTheFolderRenameIsNotRenamedIn` | 349: drop the `renamedUnder.equals(identityOf(root))` clause | not run |
| `aSaveWhoseUndoFailsSaysWhichFilesAreLeft` | Pinned 242: delete `left.add(...)` | not run |
| `aWriteBackThatFindsNothingIsNotCountedAsUndone` | Pinned 242: delete `left.add(...)` | not run |
| `withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged` | delete 415-420 | not run |
| `aMoveWhoseOldFolderWasRemovedSaysSo` | delete 454-457 | not run |
| `aMoveWhoseOldFolderCannotBeRemovedStands` | 478: replace the log line with `throw e;` | not run |
| `aRuntimeThrowWhileRemovingTheOldFolderKeepsTheNewCopy` | 481: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowAfterAMoveSaysItMoved` | 377: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowWhoseUndoFailsSaysWhichFilesAreLeft` | 354: drop `\|\| !undone` | red: nigel-VM, JUnit launcher |
| `anEntryThatCannotBeMovedBackIsNamedWithItsFolders` | 739: `false` for `now.equals(was)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhoseFolderCannotBeListedStillSucceedsAndReloads` | 947: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhoseFolderCannotBeRemovedStillSucceeds` | 947: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhoseSidecarCannotBeRemovedSaysTheScriptIsDeleted` | 941: `catch (java.nio.file.FileAlreadyExistsException e)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhosePyCannotBeRemovedFails` | 937: `dir.resolve(...).toFile().delete();` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowWhileUndoingACaseRenameUndoesTheRest` | 730: `catch (IOException e)` | red: nigel-VM, JUnit launcher |
| `CaseRenameUndoTest.anUndoStoppedPartwayNamesTheTemporaryFile` | delete 734 | red: nigel-VM, JUnit launcher |
| `aFailedReloadDoesNotReplaceTheMovedMessage` | 407: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aSaveThroughALinkToAMissingFileIsRefused` | Pinned 166: never refuse | red: nigel-VM, JUnit launcher |
| `aScriptInAReadOnlyFolderIsStillSaved` (as an ordinary user) | before Pinned 172: delete the old file, so the save needs to write the folder | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aTimeLimitBelowOneSecondIsTheDefault` | Packages 105: `return set;` | red: nigel-VM, JUnit launcher |
| `PinnedFolderTest.aWriteThatFailsPartWayIsUndone` | Pinned 173: note the file as written only after its content is | red: nigel-VM, JUnit launcher |
| `aLinkedFileInASwappedInFolderIsNeverWritten`, `theUndoOfALinkedFileDoesNotWriteIntoASwappedInFolder` (the handle route) | Pinned 209: `if (fileKey != null && !isAt(dir)) {` | red: nigel-VM, JUnit launcher |
| `theUndoOfALinkedFileDoesNotWriteIntoASwappedInFolder` (by path) | Pinned 216: the name without the link's target | red: nigel-VM, JUnit launcher |
| `aLinkedScriptFileStaysALinkAndItsTargetIsWritten` | before Pinned 172: delete the link, so a plain file replaces it | red: nigel-VM, JUnit launcher |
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
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 122: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 123: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 527: `raise` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 752: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 520: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 78: `if False:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 112: `except Exception as e:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 55: drop `UnicodeDecodeError` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 127: `pass` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 137: `if True:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 64: add `UnicodeDecodeError` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 100: `except KeyError as e:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 116: `except OSError:` | red: nigel-VM, `bridge_cache_check.py` |
| `ParserCacheTest.completionsComeBackAfterACacheFileIsCutShort` | bridge 118: `raise` | red: nigel-VM, `bridge_cache_check.py` |
| `GatewayHookStopPoolsTest.stoppingShutsThePoolsAndRemovesTheirCacheForGood` | Hook 492: delete the line | not run |
| `GatewayHookStopPoolsTest.stoppingShutsThePoolsAndRemovesTheirCacheForGood` | Exec 142: delete the line | not run |
| `GatewayHookStopPoolsTest.aPoolFinishedAfterTheStopIsShutDownAndNotUsed` | Hook 466: delete the line | not run |
| `GatewayHookStopPoolsTest.aStopDuringStartUpIsNotLoggedAsAFailure` | Hook 242-243: `throw new IllegalStateException("stopped");` | red: nigel-VM, JUnit launcher |
| `GatewayHookStopPoolsTest.aStartUpBrokenByTheStopIsNotLoggedAsAFailure` | Hook 314: `if (false)` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.theCatalogueSizesAreThoseOfTheBundledWheels` | Packages 211: pass `java.util.List.of()` for `entry.getValue().pipPackages` | not run |
| `Python3PackageManagerTest.aBundleWhoseSizeCannotBeReadStaysInTheCatalogueWithNone` | Packages 212: `catch (IOException e)` | not run |
| `Python3PackageManagerTest.theSizeOfAResourceInAJarIsItsOwn` | Packages 639: `return 0;` | not run |
| `Python3PackageManagerTest.onlyAnX64PythonOfTheSameSystemTakesTheCompiledWheels` | Packages 570: `return pythons.contains("cp399")` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.aCompiledWheelNeedsItsOwnPythonVersionAndAbi` | Packages 570: `return !python.isEmpty()` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.aRealPythonSaysWhatItWasBuiltFor` | Packages 582: an undefined name for `abi` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.theBundledVersionInstallsFromItsWheelsAloneInOnePipCall` | Packages 570: `return pythons.contains("cp399")` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.anotherPythonVersionIsOfferedOnlyThePureWheelsAndAllOfPyPI` | Packages 570: `return !python.isEmpty()` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.eachPythonIsOfferedTheWheelsItCanUse` | Packages 324: `pythonBuild()` for `askBuild(python)` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aSecondPythonThatFailsIsNamedAndTheBundleStillInstalled` | Packages 327: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.anInstallThatNeedsPyPIWithNoNetworkSaysWhyAndRecordsNothing` | Packages 750: `result.error = true ?` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aBundledWheelNeverDowngradesWhatAPackageFromPyPINeeds` | after Packages 755: `pip install --no-index --no-deps` each extracted wheel | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictPipCheckFindsFailsTheInstall` | Packages 756: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.uninstallingABundleDropsWhatAFailedAttemptRecorded` | Packages 507: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictThatWasThereBeforeIsAWarning` | Packages 780: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictThatWasThereBeforeIsAWarning` | Packages 772 and 780: compare `message`, not `output` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aPackageAlreadyThereIsLeftAlone` | Packages 836: add `"--upgrade"` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aProcessThatHangsIsStoppedAtItsTimeout` | Packages 912: `.start();` then read the pipe to its end | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aPipCheckThatCannotBeRunIsNotCalledAConflict` | Packages 769: `if (after.ran && !after.ran) {` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aStartRemovesWhatAKilledInstallLeft` | Packages 149: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aPipRunOfMinutesIsNotCutShort` | Packages 102: a default of `120` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aPipRunOfMinutesIsNotCutShort` | Packages 894: `30` for `pipSeconds` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.theTimeLimitCanBeSet` | Packages 102: `600`, the property not read | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictWhoseInstalledVersionsMovedIsNotNew` | Packages 802: the whole line as the key | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.whatPipPrintsThatIsNotAConflictDoesNotFailTheInstall` | Packages 799: every line is a conflict | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aWarningBesideARealConflictIsNotPartOfIt` | Packages 799: every line is a conflict | red: nigel-VM, JUnit launcher |
| `CaseRenameUndoTest.aCaseOnlyRenameRenamesTheFilesUnderWindowsPaths` | 652: `from.equals(to)` | red: nigel-VM, JUnit launcher |
| `aFailedReloadDoesNotFailADelete` | 952: `reloadFromDisk();` | red: nigel-VM, JUnit launcher |
| `GatewayHookStopPoolsTest.aPoolBrokenByTheStopIsNotLoggedAsAFailure` | Hook 226: `if (false) {` | red: nigel-VM, JUnit launcher |

The tests without a class named are in `ScriptsFolderSaveRaceTest`.

## Rig, `tests/package-catalog.test.js`

| Test | Break | Result |
| --- | --- | --- |
| wheels listed, bundled and versions | `packages.json`: jedi's wheel back to `0.19.2` | red: nigel-VM, `node --test` |
| no size is written down | `packages.json`: a `"sizeMb"` on a bundle | red: nigel-VM, `node --test` |

## Live, `tests/suites/scripts-faults.test.js`

| Test | Break | Result |
| --- | --- | --- |
| cannot read | 1261: `throw e;` | not run |
| cannot list | 385: `if (false)` | not run |
| second file cannot be written | 346: `boolean undone = true;` | not run |
| second file cannot be opened | delete 429-434 | not run |
| undo fails too | Pinned 242: delete `left.add(...)` | not run |
| old sidecar | 470: `new MovedException(` becomes `new IOException(` | not run |
| old folder | 478: replace the log line with `throw e;` | not run |

## Live, `tests/suites/completions-cache.test.js`

| Test | Break | Result |
| --- | --- | --- |
| a cache file cut short | bridge 123 and 527: `pass` and `raise` | not run |

## Live, `tests/suites-download/download-packages.test.js`

| Test | Break | Result |
| --- | --- | --- |
| data science bundle and `pip check` | Packages 745: delete the line | not run |
| `web` into a 3.12 default and a second 3.11 | Packages 323: `pythons.subList(pythons.size(), pythons.size())` | red, 29/12/2026 (c0d245c): the second 3.11 `cannot import requests, charset_normalizer` |

## Live, the other scripts suites

| Test | Break | Result |
| --- | --- | --- |
| scripts folder link | 1032: `Path real = scriptsPath;` | not run |
| linked folder at start | 1032: `Path real = scriptsPath;` | not run |
| scripts link re-pointed | 1058-1059: `return false;` | not run |
| link chains | 1058-1059: `return false;` | not run |
| link chains | 1034: `if (false)` | not run |
| save just after a re-point | 236: delete the line | not run |
| dangling or looping | 237: delete the line | not run |
| save into a linked folder | 290: delete the line | not run |
| swapped or replaced | 1059: drop the `rootFileKey` comparison | not run |
| swapped or replaced | 1152: delete the line | not run |
| dangling link at start | 184-186: always `throw e;` | not run |
| legacy `index.json` migration | 1422: `String folder = normalizeFolder(s.getFolderPath());` | not run |
| case-insensitive migration | 1422: `String folder = normalizeFolder(s.getFolderPath());` | not run |
