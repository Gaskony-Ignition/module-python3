# GAS-639: expected-red breaks

Break the line, see the named test fail, restore. Line numbers are of the files at the commit that holds this table. A
bare number is a line of `gateway/src/main/java/com/gaskony/python3/gateway/Python3ScriptRepository.java`; `Pinned` is
`PinnedFolder.java`, `Exec` is `Python3Executor.java`, `Packages` is `Python3PackageManager.java` and `Hook` is
`GatewayHook.java` in the same folder;
`bridge` is `gateway/src/main/resources/python_bridge.py`. Result: `red` with where it ran, or `not run`.

## Unit

| Test | Break | Result |
| --- | --- | --- |
| `ScriptSaveCollisionTest`: two creates | 534: drop `synchronized` | red: run by the reviewer |
| `ScriptSaveCollisionTest`: two editors, same version | 608: drop `synchronized` | red: run by the reviewer |
| `ScriptSaveCollisionTest`: names differing by case | 231: drop `synchronized` | red: run by the reviewer |
| `ScriptSaveCollisionTest`: a save into the folder a delete is emptying | 927: drop `synchronized` | red: run by the reviewer |
| `ScriptsFolderSwapTest.aSaveDuringATwoRenameSwapMakesNoStrayTarget` | delete 1150-1152 | not run |
| `theRootRenamedAwayAfterTheFolderStepIsRefusedClearly` | delete 437-439 | not run |
| `theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas` | 347: `boolean undone = true;` | not run |
| `aFullSwapDuringTheWritesIsRefusedAndLeavesNothing` | delete 335-338 | not run |
| `aSwapToAFolderHoldingTheSameScriptIsRefused` | 335: drop the `!folder.isAt(...)` clause | not run |
| `aFullSwapAfterAMoveIsRefusedNotReturnedAsNull` | delete 393-396 | not run |
| `aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees` | delete 462-464 | not run |
| `withNoFileKeyASwapIsToldByTheCreationTime` | Pinned 82: `return k;` | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete Pinned 363-372 | not run |
| `withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder` | delete Pinned 164 | not run |
| `aFileTheSaveCannotOpenIsSaidToBeNeverWritten` | delete 430-435 | not run |
| `aSidecarThatCannotBeReadIsSaidToBeNeverWritten` | delete Pinned 165 | not run |
| `aNewScriptsUndoIsSaidToRemoveItAgain` | Pinned 100: `" was removed again"` becomes `" was put back"` | not run |
| `aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten` | Pinned 109: `return "in an unknown state";` | not run |
| `aFileTheUndoCannotWriteThatHoldsItsOldContentIsSaidToBeAsItWas` | Pinned 112: `return "in an unknown state";` | not run |
| `aFailedCaseOnlyRenameKeepsTheOldSpellings` | 350-351: `String kept = "";` | not run |
| `aFailureRightAfterTheFolderRenameKeepsTheOldSpelling` | 350-351: `String kept = "";` | not run |
| `aNameThatCannotBeRenamedBackIsSaidToKeepItsNewSpelling` | delete 740-741 | not run |
| `aFailedSaveThatMergedTwoFoldersSaysTheyStayMerged` | delete 719 | not run |
| `aFolderRenameThatFailsHalfwayLeavesNoTemporaryName` | 693: `done.add(new CaseRename(from, from, false));` | not run |
| `aMergeThatStopsPartwayIsPutBack` | delete 818 | not run |
| `aMergeThatStopsPartwayIsPutBack` | 346: `IOException \| IllegalStateException e` | not run |
| `aTreeSwappedAfterTheFolderRenameIsNotRenamedIn` | 350: drop the `renamedUnder.equals(identityOf(root))` clause | not run |
| `aSaveWhoseUndoFailsSaysWhichFilesAreLeft` | Pinned 385: delete `left.add(...)` | not run |
| `aWriteBackThatFindsNothingIsNotCountedAsUndone` | Pinned 385: delete `left.add(...)` | not run |
| `withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged` | delete 416-421 | not run |
| `aMoveWhoseOldFolderWasRemovedSaysSo` | delete 455-458 | not run |
| `aMoveWhoseOldFolderCannotBeRemovedStands` | 479: replace the log line with `throw e;` | not run |
| `aRuntimeThrowWhileRemovingTheOldFolderKeepsTheNewCopy` | 482: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowAfterAMoveSaysItMoved` | 378: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowWhoseUndoFailsSaysWhichFilesAreLeft` | 355: drop `\|\| !undone` | red: nigel-VM, JUnit launcher |
| `anEntryThatCannotBeMovedBackIsNamedWithItsFolders` | 740: `false` for `now.equals(was)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhoseFolderCannotBeListedStillSucceedsAndReloads` | 948: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhoseFolderCannotBeRemovedStillSucceeds` | 948: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhoseSidecarCannotBeRemovedSaysTheScriptIsDeleted` | 942: `catch (java.nio.file.FileAlreadyExistsException e)` | red: nigel-VM, JUnit launcher |
| `aDeleteWhosePyCannotBeRemovedFails` | 938: `dir.resolve(...).toFile().delete();` | red: nigel-VM, JUnit launcher |
| `aRuntimeThrowWhileUndoingACaseRenameUndoesTheRest` | 731: `catch (IOException e)` | red: nigel-VM, JUnit launcher |
| `CaseRenameUndoTest.anUndoStoppedPartwayNamesTheTemporaryFile` | delete 735 | red: nigel-VM, JUnit launcher |
| `aFailedReloadDoesNotReplaceTheMovedMessage` | 408: `catch (IllegalArgumentException e)` | red: nigel-VM, JUnit launcher |
| `aSaveReplacesTheFileAndNeverTruncatesIt` | Pinned 169: write in place (`writeTo` with `TRUNCATE_EXISTING`) | red: nigel-VM, JUnit launcher |
| `aLinkedScriptFileStaysALinkAndItsTargetIsReplaced` | Pinned 169: write in place (`writeTo` with `TRUNCATE_EXISTING`) | red: nigel-VM, JUnit launcher |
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
| `Python3PackageManagerTest.theCatalogueSizesAreThoseOfTheBundledWheels` | Packages 207: pass `java.util.List.of()` for `entry.getValue().pipPackages` | not run |
| `Python3PackageManagerTest.aBundleWhoseSizeCannotBeReadStaysInTheCatalogueWithNone` | Packages 208: `catch (IOException e)` | not run |
| `Python3PackageManagerTest.theSizeOfAResourceInAJarIsItsOwn` | Packages 635: `return 0;` | not run |
| `Python3PackageManagerTest.onlyAnX64PythonOfTheSameSystemTakesTheCompiledWheels` | Packages 566: `return pythons.contains("cp399")` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.aCompiledWheelNeedsItsOwnPythonVersionAndAbi` | Packages 566: `return !python.isEmpty()` | red: nigel-VM, JUnit launcher |
| `Python3PackageManagerTest.aRealPythonSaysWhatItWasBuiltFor` | Packages 578: an undefined name for `abi` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.theBundledVersionInstallsFromItsWheelsAloneInOnePipCall` | Packages 566: `return pythons.contains("cp399")` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.anotherPythonVersionIsOfferedOnlyThePureWheelsAndAllOfPyPI` | Packages 566: `return !python.isEmpty()` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.eachPythonIsOfferedTheWheelsItCanUse` | Packages 320: `pythonBuild()` for `askBuild(python)` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aSecondPythonThatFailsIsNamedAndTheBundleStillInstalled` | Packages 323: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.anInstallThatNeedsPyPIWithNoNetworkSaysWhyAndRecordsNothing` | Packages 746: `result.error = true ?` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aBundledWheelNeverDowngradesWhatAPackageFromPyPINeeds` | after Packages 751: `pip install --no-index --no-deps` each extracted wheel | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictPipCheckFindsFailsTheInstall` | Packages 752: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.uninstallingABundleDropsWhatAFailedAttemptRecorded` | Packages 503: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictThatWasThereBeforeIsAWarning` | Packages 776: delete the line | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictThatWasThereBeforeIsAWarning` | Packages 768 and 776: compare `message`, not `output` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aPackageAlreadyThereIsLeftAlone` | Packages 832: add `"--upgrade"` | not run |
| `PackageBundleInstallTest.aProcessThatHangsIsStoppedAtItsTimeout` | Packages 908: `.start();` then read the pipe to its end | not run |
| `PackageBundleInstallTest.aPipCheckThatCannotBeRunIsNotCalledAConflict` | Packages 765: `if (after.ran && !after.ran) {` | not run |
| `PackageBundleInstallTest.aStartRemovesWhatAKilledInstallLeft` | Packages 145: delete the line | not run |
| `PackageBundleInstallTest.aPipRunOfMinutesIsNotCutShort` | Packages 102: a default of `120` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aPipRunOfMinutesIsNotCutShort` | Packages 890: `30` for `pipSeconds` | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.theTimeLimitCanBeSet` | Packages 102: `600;`, the property not read | red: nigel-VM, JUnit launcher |
| `PackageBundleInstallTest.aConflictWhoseInstalledVersionsMovedIsNotNew` | Packages 798: the whole line as the key | not run |
| `PackageBundleInstallTest.whatPipPrintsThatIsNotAConflictDoesNotFailTheInstall` | Packages 795: every line is a conflict | not run |
| `PackageBundleInstallTest.aWarningBesideARealConflictIsNotPartOfIt` | Packages 795: every line is a conflict | not run |
| `aLinkedFileInASwappedInFolderIsNeverWritten`, `theUndoOfALinkedFileDoesNotWriteIntoASwappedInFolder` (the handle route; by path the earlier folder check already refuses) | Pinned 243: `if (found == null) {` | red: nigel-VM, JUnit launcher |
| `aScriptInAReadOnlyFolderIsStillSaved` (as an ordinary user), `PinnedFolderTest.aFileThatCannotBeReplacedIsWrittenInPlace` | Pinned 212: always `throw e` | red: nigel-VM, JUnit launcher |
| `PinnedFolderTest.aTemporaryThatCannotBeWrittenLeavesTheFileAlone` | Pinned 212: `if (there == null) {` | red: nigel-VM, JUnit launcher |
| `PinnedFolderTest.aFileMadeThroughALinkAndWrittenPartWayIsRemoved` | Pinned 271: `attributes(name);` | red: nigel-VM, JUnit launcher |
| `PinnedFolderTest.undoingAFileMadeThroughALinkRemovesTheFileAndKeepsTheLink` | Pinned 379: `remove(name);` | red: nigel-VM, JUnit launcher |
| `PinnedFolderTest.theReplacementKeepsTheGroupAndPermissions` | Pinned 318: delete the line | red: nigel-VM, JUnit launcher |
| `aStartRemovesOldUnfinishedSavesAndNoOtherFile` | `ScriptFiles.java` 76: delete only when `file == null` | red: nigel-VM, JUnit launcher |
| `aStartRemovesOldUnfinishedSavesAndNoOtherFile` | `ScriptFiles.java` 74: drop the age test | red: nigel-VM, JUnit launcher |
| `CaseRenameUndoTest.aCaseOnlyRenameRenamesTheFilesUnderWindowsPaths` | 653: `from.equals(to)` | red: nigel-VM, JUnit launcher |
| `aFailedReloadDoesNotFailADelete` | 953: `reloadFromDisk();` | red: nigel-VM, JUnit launcher |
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
| cannot read | 1262: `throw e;` | not run |
| cannot list | 386: `if (false)` | not run |
| second file cannot be written | 347: `boolean undone = true;` | not run |
| second file cannot be opened | delete 430-435 | not run |
| undo fails too | Pinned 385: delete `left.add(...)` | not run |
| old sidecar | 471: `new MovedException(` becomes `new IOException(` | not run |
| old folder | 479: replace the log line with `throw e;` | not run |

## Live, `tests/suites/completions-cache.test.js`

| Test | Break | Result |
| --- | --- | --- |
| a cache file cut short | bridge 123 and 527: `pass` and `raise` | not run |

## Live, `tests/suites-download/download-packages.test.js`

| Test | Break | Result |
| --- | --- | --- |
| data science bundle and `pip check` | Packages 741: delete the line | not run |
| `web` into a 3.12 default and a second 3.11 | Packages 319: `pythons.subList(pythons.size(), pythons.size())` | not run |

## Live, the other scripts suites

| Test | Break | Result |
| --- | --- | --- |
| scripts folder link | 1033: `Path real = scriptsPath;` | not run |
| linked folder at start | 1033: `Path real = scriptsPath;` | not run |
| scripts link re-pointed | 1059-1060: `return false;` | not run |
| link chains | 1059-1060: `return false;` | not run |
| link chains | 1035: `if (false)` | not run |
| save just after a re-point | 237: delete the line | not run |
| dangling or looping | 238: delete the line | not run |
| save into a linked folder | 291: delete the line | not run |
| swapped or replaced | 1060: drop the `rootFileKey` comparison | not run |
| swapped or replaced | 1153: delete the line | not run |
| dangling link at start | 184-186: always `throw e;` | not run |
| legacy `index.json` migration | 1423: `String folder = normalizeFolder(s.getFolderPath());` | not run |
| case-insensitive migration | 1423: `String folder = normalizeFolder(s.getFolderPath());` | not run |
