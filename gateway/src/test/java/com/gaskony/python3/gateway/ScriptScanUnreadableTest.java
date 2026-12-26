package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * A folder the gateway user cannot read (a copy made by another user, a wrong chmod) used to stop the whole scan, and the
 * empty result replaced the index: every saved script vanished from the list and from callScript. Root reads every folder,
 * so these run only as an ordinary user, the way the gateway runs.
 */
class ScriptScanUnreadableTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;
    Path scripts;
    Path locked;

    @BeforeEach
    void open() throws Exception {
        repo = new Python3ScriptRepository(dir);
        scripts = dir.resolve("scripts");
    }

    @AfterEach
    void stop() throws Exception {
        repo.close();
        // let @TempDir clean up
        Files.setPosixFilePermissions(scripts, PosixFilePermissions.fromString("rwx------"));
        if (locked != null && Files.exists(locked)) {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
        }
    }

    @Test
    void anUnreadableFolderIsSkippedAndTheRestIsKept() throws Exception {
        repo.saveScript("kept", "result=1", "", "me", "Open", "1.0", "");
        locked = scripts.resolve("Locked");
        Files.createDirectories(locked);
        Files.writeString(locked.resolve("hidden.py"), "result=2");
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"));
        assumeFalse(Files.isReadable(locked), "running as root, which reads every folder");

        repo.saveScript("added", "result=3", "", "me", "Open", "1.0", "");   // rescans the tree

        assertThat(names()).containsExactlyInAnyOrder("Open/added", "Open/kept");
    }

    @Test
    void aFolderWhoseFilesCannotBeStatedIsSkippedAndTheRestIsKept() throws Exception {
        repo.saveScript("kept", "result=1", "", "me", "Open", "1.0", "");
        locked = scripts.resolve("NoSearch");
        Files.createDirectories(locked);
        Files.writeString(locked.resolve("hidden.py"), "result=2");
        // listable but not searchable: the walk finds the names but cannot read their attributes
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("r--r--r--"));
        assumeFalse(Files.isExecutable(locked), "running as root, which reads every folder");

        repo.saveScript("added", "result=3", "", "me", "Open", "1.0", "");

        assertThat(names()).containsExactlyInAnyOrder("Open/added", "Open/kept");
    }

    @Test
    void aScanThatCannotReadTheRootKeepsTheScriptsAlreadyLoaded() throws Exception {
        repo.saveScript("kept", "result=1", "", "me", "Open", "1.0", "");
        // the root can be passed through but not listed, so the save can still write into Open
        Files.setPosixFilePermissions(scripts, PosixFilePermissions.fromString("-wx------"));
        assumeFalse(Files.isReadable(scripts), "running as root, which reads every folder");

        repo.saveScript("added", "result=3", "", "me", "Open", "1.0", "");

        assertThat(names()).containsExactly("Open/kept");
    }

    private List<String> names() {
        return repo.listScripts().stream().map(m -> m.getFolderPath() + "/" + m.getName()).collect(Collectors.toList());
    }
}
