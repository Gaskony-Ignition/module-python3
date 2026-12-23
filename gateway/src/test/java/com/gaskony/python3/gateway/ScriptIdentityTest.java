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
        try {
            Files.writeString(dir.resolve("scripts/T/twin.py"), "result=2");
        } catch (Exception e) {
            return;
        }
        try (var files = Files.list(dir.resolve("scripts/T"))) {
            if (files.count() != 2) {
                return;   // a case-insensitive file system cannot hold both; nothing to test there
            }
        }
        repo = new Python3ScriptRepository(dir);
        assertThat(repo.getNameCollisions()).hasSize(1);
        assertThat(repo.getNameCollisions().get(0)).contains("T/Twin.py").contains("T/twin.py");
        assertThat(repo.listScripts()).hasSize(1);
    }

    /**
     * A folder created while the watcher is busy with another change (inside its debounce window) used to go
     * unwatched, so a later delete in it was never noticed and the script stayed in the index.
     */
    @Test
    void aFolderCreatedDuringAnotherChangeIsStillWatched() throws Exception {
        Path scripts = dir.resolve("scripts");
        Files.createDirectories(scripts);
        for (int round = 0; round < 5; round++) {
            Path trigger = scripts.resolve("trigger" + round + ".py");
            Path folder = scripts.resolve("Late" + round);
            Files.writeString(trigger, "result=1");        // starts the watcher's debounce
            Thread.sleep(60);
            Files.createDirectories(folder);                // arrives inside the window
            Files.writeString(folder.resolve("inner.py"), "result=2");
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
