package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A folder the gateway user cannot read (a copy made by another user, a wrong chmod) used to stop the whole scan, and the
 * empty result replaced the index: every saved script vanished from the list and from callScript. As an ordinary user, the
 * way the gateway runs, each test takes the permission away for real. Root reads every folder whatever its mode, so as root
 * the same path is made unreadable through the repository's test seam instead: every test runs, and none is skipped.
 */
class ScriptScanUnreadableTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;
    Path scripts;
    Path locked;
    final Set<Path> unreadable = ConcurrentHashMap.newKeySet();

    @BeforeEach
    void open() throws Exception {
        repo = new Python3ScriptRepository(dir);
        scripts = dir.resolve("scripts");
        repo.setUnreadableForTesting(unreadable::contains);
    }

    /** Sets {@code mode} on {@code target}; if that did not take {@code readable} away (root), the seam fails {@code failing}. */
    private void takeAway(Path target, String mode, Predicate<Path> readable, Path failing) throws Exception {
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString(mode));
        if (readable.test(target)) {
            unreadable.add(failing);
        }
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
        takeAway(locked, "---------", Files::isReadable, locked);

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
        takeAway(locked, "r--r--r--", Files::isExecutable, locked.resolve("hidden.py"));

        repo.saveScript("added", "result=3", "", "me", "Open", "1.0", "");

        assertThat(names()).containsExactlyInAnyOrder("Open/added", "Open/kept");
    }

    @Test
    void aScanThatCannotReadTheRootKeepsTheScriptsAlreadyLoaded() throws Exception {
        repo.saveScript("kept", "result=1", "", "me", "Open", "1.0", "");
        // the root can be passed through but not listed, so the save can still write into Open
        takeAway(scripts, "-wx------", Files::isReadable, scripts);

        repo.saveScript("added", "result=3", "", "me", "Open", "1.0", "");

        assertThat(names()).containsExactly("Open/kept");
    }

    private List<String> names() {
        return repo.listScripts().stream().map(m -> m.getFolderPath() + "/" + m.getName()).collect(Collectors.toList());
    }
}
