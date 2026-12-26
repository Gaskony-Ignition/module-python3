package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    /** Folders a test took the permission away from, given it back after. */
    final List<Path> restore = new ArrayList<>();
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
        for (Path p : restore) {
            if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
                continue;   // moved since it was added: the path it was moved to is on the list too
            }
            Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rwx------"));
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

        // written, but it cannot be listed: the save says so (it used to answer null, which the handlers did not expect)
        assertThatThrownBy(() -> repo.saveScript("added", "result=3", "", "me", "Open", "1.0", ""))
                .isInstanceOf(java.io.IOException.class).hasMessageContaining("could not be read to list it");

        assertThat(names()).containsExactly("Open/kept");
        // r12 4: a save over a script the index still holds (as it was) says so too, not success with the old content
        assertThatThrownBy(() -> repo.saveScript("kept", "result=4", "", "me", "Open", "1.0", ""))
                .isInstanceOf(java.io.IOException.class).hasMessageContaining("could not be read to list it");
    }

    @Test
    void theWatcherStartsWithAnUnreadableFolderInTheTree() throws Exception {
        repo.saveScript("kept", "result=1", "", "me", "Open", "1.0", "");
        locked = scripts.resolve("Locked");
        Files.createDirectories(locked);
        takeAway(locked, "---------", Files::isReadable, locked);
        repo.close();
        repo = new Python3ScriptRepository(dir, unreadable::contains);   // a gateway starting with the folder already there

        Files.writeString(scripts.resolve("Open").resolve("dropped.py"), "result=2");   // out of band: only the watcher sees it

        waitFor(() -> repo.loadScriptByPath("Open/dropped") != null, "a script dropped in after startup is loaded");
    }

    @Test
    void aRescanThatMeetsAnUnreadableFolderStillWatchesTheFoldersAfterIt() throws Exception {
        // made outside the tree and moved in whole, so one pass registers it; its first-listed subfolder is the unreadable one,
        // so the walk meets it before the others (a walk lists a folder in the same order as Files.list)
        Path batch = dir.resolve("Batch");
        for (String n : List.of("NewA", "NewB", "NewC")) {
            Files.createDirectories(batch.resolve(n));
        }
        Files.writeString(batch.resolve("trigger.py"), "result=1");
        List<Path> order;
        try (Stream<Path> s = Files.list(batch)) {
            order = s.filter(Files::isDirectory).map(Path::getFileName).collect(Collectors.toList());
        }
        Path moved = scripts.resolve("Batch");
        Path first = batch.resolve(order.get(0));
        restore.add(first);   // given back where it is if the test fails before the move
        takeAway(first, "---------", Files::isReadable, moved.resolve(order.get(0)));

        Files.move(batch, moved);
        restore.add(moved.resolve(order.get(0)));
        waitFor(() -> repo.loadScriptByPath("Batch/trigger") != null, "the moved-in folder is scanned");

        // the pass that scanned it has registered it: a script made now in a later folder is seen only if that folder is watched
        for (Path later : order.subList(1, order.size())) {
            Files.writeString(moved.resolve(later).resolve("late.py"), "result=2");
        }
        for (Path later : order.subList(1, order.size())) {
            waitFor(() -> repo.loadScriptByPath("Batch/" + later + "/late") != null,
                    "a script made in " + later + ", listed after the unreadable folder, is loaded");
        }
    }

    private static void waitFor(BooleanSupplier c, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(c.getAsBoolean()).as(what).isTrue();
    }

    private List<String> names() {
        return repo.listScripts().stream().map(m -> m.getFolderPath() + "/" + m.getName()).collect(Collectors.toList());
    }
}
