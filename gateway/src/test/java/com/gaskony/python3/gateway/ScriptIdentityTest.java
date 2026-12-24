package com.gaskony.python3.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A script is identified by its folder and its name. A save replaces only the script at that folder and name; a move
 * happens only when the caller names the script it moves; nothing is removed because another script has the same name.
 */
class ScriptIdentityTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;

    @BeforeEach
    void open() throws Exception {
        repo = new Python3ScriptRepository(dir);
    }

    private void save(String name, String folder, String code) throws Exception {
        repo.saveScript(name, code, "", "me", folder, "1.0", "");
    }

    @Test
    void anInitInEachFolderCoexists() throws Exception {
        save("__init__", "A", "result='a'");
        save("__init__", "B", "result='b'");
        assertThat(repo.loadScriptByPath("A/__init__").getCode()).isEqualTo("result='a'");
        assertThat(repo.loadScriptByPath("B/__init__").getCode()).isEqualTo("result='b'");
        assertThat(repo.listScripts()).hasSize(2);
    }

    @Test
    void theSameNameInTwoFoldersAreTwoScripts() throws Exception {
        save("report", "Daily", "result=1");
        save("report", "Weekly", "result=2");
        assertThat(repo.listScripts()).hasSize(2);
        assertThat(repo.loadScriptByPath("Daily/report").getCode()).isEqualTo("result=1");
        // saving again into Weekly replaces only Weekly's
        save("report", "Weekly", "result=3");
        assertThat(repo.loadScriptByPath("Daily/report").getCode()).isEqualTo("result=1");
        assertThat(repo.loadScriptByPath("Weekly/report").getCode()).isEqualTo("result=3");
    }

    @Test
    void aNameThatDiffersOnlyByCaseInTheSameFolderIsRefusedNotAReplacement() throws Exception {
        save("Report", "Daily", "result=1");
        assertThatThrownBy(() -> save("report", "Daily", "result=2"))
            .isInstanceOf(ScriptConflictException.class).hasMessageContaining("'Report' already exists").hasMessageContaining("not case-sensitive");
        assertThat(repo.loadScriptByPath("Daily/Report").getCode()).isEqualTo("result=1");
        save("Report", "Daily", "result=9");   // the exact name replaces
        assertThat(repo.loadScriptByPath("Daily/Report").getCode()).isEqualTo("result=9");
        // a different case in ANOTHER folder is a different script
        save("report", "Weekly", "result=5");
        assertThat(repo.loadScriptByPath("Daily/Report").getCode()).isEqualTo("result=9");
    }

    @Test
    void aMoveHappensOnlyWhenTheCallerNamesTheScriptToMove() throws Exception {
        save("mover", "Old", "result=1");
        save("other", "Old", "result=2");
        repo.saveScript("mover", "result=1", "", "me", "New", "1.0", "", "Old/mover");
        assertThat(repo.loadScriptByPath("New/mover")).isNotNull();
        assertThat(repo.loadScriptByPath("Old/mover")).isNull();
        assertThat(repo.loadScriptByPath("Old/other")).isNotNull();
        assertThat(Files.exists(dir.resolve("scripts/Old/mover.py"))).isFalse();
    }

    @Test
    void aMoveOntoAnExistingScriptIsRefusedAndNothingIsLost() throws Exception {
        save("a", "X", "result=1");
        save("a", "Y", "result=2");
        assertThatThrownBy(() -> repo.saveScript("a", "result=1", "", "me", "Y", "1.0", "", "X/a"))
            .isInstanceOf(ScriptConflictException.class).hasMessageContaining("already exists");
        assertThat(repo.loadScriptByPath("X/a").getCode()).isEqualTo("result=1");
        assertThat(repo.loadScriptByPath("Y/a").getCode()).isEqualTo("result=2");
    }

    @Test
    void aNameInSeveralFoldersIsAmbiguousForLoadAndDeleteUntilTheFolderIsGiven() throws Exception {
        save("dup", "A", "result=1");
        save("dup", "B", "result=2");
        assertThatThrownBy(() -> repo.loadScript("dup")).isInstanceOf(ScriptConflictException.class).hasMessageContaining("Folder/Name");
        assertThatThrownBy(() -> repo.deleteScript("dup")).isInstanceOf(ScriptConflictException.class);
        assertThat(repo.listScripts()).hasSize(2);
        assertThat(repo.deleteScript("A/dup")).isTrue();
        assertThat(repo.loadScriptByPath("B/dup")).isNotNull();
        assertThat(repo.loadScript("dup").getFolderPath()).isEqualTo("B");   // now unique
    }

    @Test
    void renamingNamesThePreviousScriptAndLeavesTheSameNameElsewhereAlone() throws Exception {
        save("old", "F", "result=1");
        save("old", "G", "result=2");
        repo.saveScript("new", "result=1", "", "me", "F", "1.0", "", "F/old");
        assertThat(repo.loadScriptByPath("F/new")).isNotNull();
        assertThat(repo.loadScriptByPath("F/old")).isNull();
        assertThat(repo.loadScriptByPath("G/old").getCode()).isEqualTo("result=2");
    }

    @Test
    void aCaseOnlyRenameThatNamesItsSourceIsAllowedAndLeavesOneScript() throws Exception {
        save("report", "A", "result=1");
        repo.saveScript("Report", "result=1", "", "me", "A", "1.0", "", "A/report");
        assertThat(repo.listScripts()).hasSize(1);
        assertThat(repo.loadScriptByPath("A/report").getName()).isEqualTo("Report");
        try (var files = Files.list(dir.resolve("scripts/A"))) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactlyInAnyOrder("Report.py", "Report.meta.json");
        }
        // and without naming the source it is still refused
        assertThatThrownBy(() -> save("REPORT", "A", "x")).isInstanceOf(ScriptConflictException.class)
            .hasMessageContaining("rename it from its previous name");
    }

    @Test
    void twoFilesDifferingOnlyByCaseAreBothNamedInAWarningAndTheFirstIsKept() throws Exception {
        Files.createDirectories(dir.resolve("scripts/T"));
        Files.writeString(dir.resolve("scripts/T/Twin.py"), "result=1");
        Files.writeString(dir.resolve("scripts/T/twin.py"), "result=2");
        try (var files = Files.list(dir.resolve("scripts/T"))) {
            // a case-insensitive file system cannot hold both files: the test is then reported as skipped, not as passed
            org.junit.jupiter.api.Assumptions.assumeTrue(files.count() == 2, "case-insensitive file system");
        }
        repo = new Python3ScriptRepository(dir);
        assertThat(repo.getNameCollisions()).hasSize(1);
        assertThat(repo.getNameCollisions().get(0)).contains("T/Twin.py").contains("T/twin.py");
        assertThat(repo.listScripts()).hasSize(1);
    }

    @Test
    void createRefusesAnExistingScriptInAnyCaseAndLeavesItUntouched() throws Exception {
        save("report", "A", "result='precious'");
        assertThatThrownBy(() -> repo.createScript("report", "result='new'", "", "me", "A", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class).hasMessageContaining("already exists");
        assertThatThrownBy(() -> repo.createScript("REPORT", "result='new'", "", "me", "a", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class);
        assertThat(repo.loadScriptByPath("A/report").getCode()).isEqualTo("result='precious'");
        repo.createScript("report", "result='other folder'", "", "me", "B", "1.0", "");   // a different folder is fine
        assertThat(repo.listScripts()).hasSize(2);
    }

    @Test
    void twoCallersCreatingTheSameScriptAtOnceGetOneWinnerAndOneRefusal() throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        java.util.concurrent.atomic.AtomicInteger won = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger refused = new java.util.concurrent.atomic.AtomicInteger();
        var go = new java.util.concurrent.CountDownLatch(1);
        for (int i = 0; i < 8; i++) {
            final int n = i;
            pool.submit(() -> {
                try {
                    go.await();
                    repo.createScript("race", "result=" + n, "", "me", "R", "1.0", "");
                    won.incrementAndGet();
                } catch (ScriptConflictException e) {
                    refused.incrementAndGet();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        go.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(won.get()).isEqualTo(1);
        assertThat(refused.get()).isEqualTo(7);
    }

    @Test
    void aFolderRenamedOnlyInCaseIsMovedNotDuplicated() throws Exception {
        save("one", "Alpha", "result=1");
        save("two", "Alpha/Sub", "result=2");
        repo.saveScript("one", "result=1", "", "me", "alpha", "1.0", "", "Alpha/one");
        repo.saveScript("two", "result=2", "", "me", "alpha/Sub", "1.0", "", "Alpha/Sub/two");
        try (var top = Files.list(dir.resolve("scripts"))) {
            assertThat(top.map(f -> f.getFileName().toString())).containsExactly("alpha");
        }
        assertThat(repo.listScripts()).hasSize(2);
        assertThat(repo.loadScriptByPath("alpha/one").getFolderPath()).isEqualTo("alpha");
        assertThat(repo.loadScriptByPath("alpha/Sub/two").getCode()).isEqualTo("result=2");
    }

    @Test
    void aSaveNamingTheFolderInAnotherCaseUsesTheFolderThatIsThere() throws Exception {
        save("one", "Alpha", "result=1");
        save("two", "alpha", "result=2");
        try (var top = Files.list(dir.resolve("scripts"))) {
            assertThat(top.map(f -> f.getFileName().toString())).containsExactly("Alpha");
        }
        assertThat(repo.loadScriptByPath("Alpha/two")).isNotNull();
    }

    @Test
    void aCaseOnlyRenameKeepsTheScriptsCodeAndDescriptionAndLeavesNoStrayFiles() throws Exception {
        repo.saveScript("report", "result=7", "my description", "me", "A", "1.0", "3.12");
        repo.saveScript("Report", "result=7", "my description", "me", "A", "1.0", "3.12", "A/report");
        var s = repo.loadScriptByPath("A/Report");
        assertThat(s.getCode()).isEqualTo("result=7");
        assertThat(s.getDescription()).isEqualTo("my description");
        assertThat(s.getPythonVersion()).isEqualTo("3.12");
        try (var files = Files.list(dir.resolve("scripts/A"))) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactlyInAnyOrder("Report.py", "Report.meta.json");
        }
    }

    @Test
    void aSaveOverANewerVersionIsRefusedAndAMatchingOneSucceeds() throws Exception {
        save("shared", "F", "result='v1'");
        String mine = Python3ScriptRepository.hashOf(repo.loadScriptByPath("F/shared"));   // both editors opened v1
        repo.saveScriptIfUnchanged(mine, "shared", "result='theirs'", "", "me", "F", "1.0", "");   // the first to save wins
        assertThatThrownBy(() -> repo.saveScriptIfUnchanged(mine, "shared", "result='mine'", "", "me", "F", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class).hasMessageContaining("changed by someone else");
        assertThat(repo.loadScriptByPath("F/shared").getCode()).isEqualTo("result='theirs'");
        String now = Python3ScriptRepository.hashOf(repo.loadScriptByPath("F/shared"));
        repo.saveScriptIfUnchanged(now, "shared", "result='mine'", "", "me", "F", "1.0", "");
        assertThat(repo.loadScriptByPath("F/shared").getCode()).isEqualTo("result='mine'");
        // a null hash overwrites on purpose (after the user chose to), as long as the script is there
        repo.saveScriptIfUnchanged(null, "shared", "result='forced'", "", "me", "F", "1.0", "");
        assertThat(repo.loadScriptByPath("F/shared").getCode()).isEqualTo("result='forced'");
    }

    @Test
    void aSaveOverAScriptThatWasRenamedOrDeletedIsRefusedAndNothingComesBack() throws Exception {
        save("gone", "F", "result=1");
        String h = Python3ScriptRepository.hashOf(repo.loadScriptByPath("F/gone"));
        repo.saveScript("renamed", "result=1", "", "me", "F", "1.0", "", "F/gone");
        assertThatThrownBy(() -> repo.saveScriptIfUnchanged(h, "gone", "result='old'", "", "me", "F", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class).hasMessageContaining("no longer there");
        assertThatThrownBy(() -> repo.saveScriptIfUnchanged(null, "gone", "result='old'", "", "me", "F", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class);
        assertThat(repo.loadScriptByPath("F/gone")).isNull();
        assertThat(repo.listScripts()).hasSize(1);
    }

    @Test
    void aCaseOnlyFolderRenameTakesTheFilesThatAreNotScriptsWithIt() throws Exception {
        save("x", "RvBeta", "result=1");
        Files.writeString(dir.resolve("scripts/RvBeta/README.txt"), "notes");
        repo.saveScript("x", "result=1", "", "me", "rvbeta", "1.0", "", "RvBeta/x");
        try (var top = Files.list(dir.resolve("scripts"))) {
            assertThat(top.map(f -> f.getFileName().toString())).containsExactly("rvbeta");
        }
        try (var files = Files.list(dir.resolve("scripts/rvbeta"))) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactlyInAnyOrder("x.py", "x.meta.json", "README.txt");
        }
    }

    /** Every file and folder under scripts/, as paths relative to it: what a refused rename must leave as it was. */
    private java.util.List<String> tree() throws Exception {
        Path root = dir.resolve("scripts");
        try (var w = Files.walk(root)) {
            return w.filter(x -> !x.equals(root)).map(x -> root.relativize(x).toString()).sorted().toList();
        }
    }

    @Test
    void aRefusedTwoLevelCaseOnlyFolderRenameMovesNothingAndNamesTheFoldersThatClash() throws Exception {
        // review 8, N26: the first level (Pa -> pa) merges cleanly, the second (Qb -> qb) clashes on x.txt
        save("s", "Pa/Qb", "result=1");
        Files.writeString(dir.resolve("scripts/Pa/Qb/x.txt"), "one");
        Files.createDirectories(dir.resolve("scripts/Pa/qb"));
        Files.writeString(dir.resolve("scripts/Pa/qb/x.txt"), "two");
        java.util.List<String> before = tree();
        assertThatThrownBy(() -> repo.saveScript("s", "result=1", "", "me", "pa/qb", "1.0", "", "Pa/Qb/s"))
            .isInstanceOf(ScriptConflictException.class)
            .hasMessageContaining("'Pa/Qb'").hasMessageContaining("'Pa/qb'").hasMessageContaining("x.txt")
            .hasMessageContaining("Nothing was moved");
        assertThat(tree()).isEqualTo(before);
        assertThat(repo.loadScriptByPath("Pa/Qb/s")).isNotNull();
    }

    @Test
    void movingTheLastScriptsOutOfAFolderRemovesTheEmptyFolders() throws Exception {
        save("a", "Old/Sub", "result=1");
        save("b", "Old", "result=2");
        repo.saveScript("a", "result=1", "", "me", "New/Sub", "1.0", "", "Old/Sub/a");
        repo.saveScript("b", "result=2", "", "me", "New", "1.0", "", "Old/b");
        assertThat(Files.exists(dir.resolve("scripts/Old"))).isFalse();
        assertThat(Files.exists(dir.resolve("scripts/New/Sub/a.py"))).isTrue();
    }

    @Test
    void aSaveAfterACaseOnlyRenameElsewhereSaysItWasRenamed() throws Exception {
        save("report", "Q1", "result=1");
        String h = Python3ScriptRepository.hashOf(repo.loadScriptByPath("Q1/report"));
        repo.saveScript("Report", "result=1", "", "me", "Q1", "1.0", "", "Q1/report");
        assertThatThrownBy(() -> repo.saveScriptIfUnchanged(h, "report", "result=2", "", "me", "Q1", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class)
            .hasMessageContaining("renamed to 'Q1/Report'").hasMessageNotContaining("already exists");
        assertThat(repo.loadScriptByPath("Q1/Report").getCode()).isEqualTo("result=1");
    }

    @Test
    void aChangeToOnlyTheDescriptionOrPythonVersionChangesTheVersionStamp() throws Exception {
        repo.saveScript("d", "result=1", "orig", "me", "Q2", "1.0", "");
        String h = Python3ScriptRepository.hashOf(repo.loadScriptByPath("Q2/d"));
        repo.saveScriptIfUnchanged(h, "d", "result=1", "theirs", "me", "Q2", "1.0", "");
        assertThatThrownBy(() -> repo.saveScriptIfUnchanged(h, "d", "result=1", "orig", "me", "Q2", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class).hasMessageContaining("changed by someone else");
        assertThat(repo.loadScriptByPath("Q2/d").getDescription()).isEqualTo("theirs");
        String h2 = Python3ScriptRepository.hashOf(repo.loadScriptByPath("Q2/d"));
        repo.saveScriptIfUnchanged(h2, "d", "result=1", "theirs", "me", "Q2", "1.0", "3.12");
        assertThat(Python3ScriptRepository.hashOf(repo.loadScriptByPath("Q2/d"))).isNotEqualTo(h2);
    }

    @Test
    void anOverwriteWithTheAnyVersionStampStillNeedsTheScriptToBeThere() throws Exception {
        save("o", "Q5", "result=1");
        repo.saveScriptIfUnchanged(Python3ScriptRepository.ANY_VERSION, "o", "result=2", "", "me", "Q5", "1.0", "");
        assertThat(repo.loadScriptByPath("Q5/o").getCode()).isEqualTo("result=2");
        repo.deleteScript("Q5/o");
        assertThatThrownBy(() -> repo.saveScriptIfUnchanged(Python3ScriptRepository.ANY_VERSION, "o", "result=3", "", "me", "Q5", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class).hasMessageContaining("no longer there");
        assertThat(repo.loadScriptByPath("Q5/o")).isNull();
    }

    /**
     * A folder created while the watcher is busy with another change (inside its debounce window) used to go
     * unwatched, so a later delete in it was never noticed and the script stayed in the index.
     */
    @Test
    void aFolderCreatedDuringAnotherChangeIsStillWatched() throws Exception {
        Path scripts = dir.resolve("scripts");
        Files.createDirectories(scripts);
        for (int round = 0; round < 3; round++) {
            Path folder = scripts.resolve("Late" + round);
            // the hook runs on the watcher thread as it enters its debounce window: the folder arrives inside it, with no sleep
            repo.setDebounceHookForTesting(() -> {
                try {
                    Files.createDirectories(folder);
                    Files.writeString(folder.resolve("inner.py"), "result=2");
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            Files.writeString(scripts.resolve("trigger" + round + ".py"), "result=1");   // starts the debounce
            String path = "Late" + round + "/inner";
            waitFor(() -> repo.loadScriptByPath(path) != null, "the new folder's script is loaded");
            Files.delete(folder.resolve("inner.py"));
            waitFor(() -> repo.loadScriptByPath(path) == null, "the delete in the new folder is noticed");
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier c, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(c.getAsBoolean()).as(what).isTrue();
    }
}
