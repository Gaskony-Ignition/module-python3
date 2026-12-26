package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Changes to the scripts folder that keep its real path, or that only the watcher's tick sees: a linked target swapped in by
 * two renames, an empty target removed and made again, the tick under steady events beside the scripts folder, a plain
 * scripts folder replaced by a file, and the test hook seeing a tick's pass (review r9 findings 1, 2, 3 and 5); a save
 * during a two-rename swap, and the "replaced" log line (review r10 findings 1 and 2).
 */
class ScriptsFolderSwapTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;
    Path base;
    Path scripts;

    @BeforeEach
    void layout() throws Exception {
        base = Files.createDirectories(dir.resolve("python3-integration"));
        scripts = base.resolve("scripts");
    }

    @AfterEach
    void stop() {
        if (repo != null) {
            repo.setDebounceHookForTesting(null);
            repo.close();
        }
    }

    /** r9 finding 1, probe P1: {@code mv T T.old; mv T.new T} behind {@code scripts -> disk/T}: the new folder is followed. */
    @Test
    void aTargetSwappedInByTwoRenamesIsFollowed() throws Exception {
        Path disk = Files.createDirectories(dir.resolve("disk"));
        Path target = Files.createDirectories(disk.resolve("T"));
        Files.writeString(target.resolve("a.py"), "result=1");
        Path next = Files.createDirectories(disk.resolve("T.new"));
        Files.writeString(next.resolve("b.py"), "result=2");
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("a")).isNotNull();

        Files.move(target, disk.resolve("T.old"));
        Files.move(next, target);

        waitFor(() -> repo.loadScriptByPath("b") != null && repo.loadScriptByPath("a") == null,
                "the folder swapped in replaces the old one's scripts");
        Files.writeString(target.resolve("c.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("c") != null, "the folder swapped in is watched");
    }

    /** r9 finding 1, probe P2: an empty target removed and made again: a script dropped into it is seen. */
    @Test
    void anEmptyTargetRemovedAndMadeAgainIsWatched() throws Exception {
        Path target = Files.createDirectories(dir.resolve("disk").resolve("T"));
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);

        Files.delete(target);
        Files.createDirectory(target);
        Files.writeString(target.resolve("n.py"), "result=1");

        waitFor(() -> repo.loadScriptByPath("n") != null, "a script in the target made again is loaded");
    }

    /** r9 finding 2, probe P3: a middle link re-pointed while a file beside the scripts folder is written every 0.7 s. */
    @Test
    void theTickRunsUnderSteadyEventsBesideTheScriptsFolder() throws Exception {
        Path diskA = Files.createDirectories(dir.resolve("diskA").resolve("T")).getParent();
        Path diskB = Files.createDirectories(dir.resolve("diskB").resolve("T")).getParent();
        Files.writeString(diskB.resolve("T").resolve("inB.py"), "result=1");
        Path mnt = dir.resolve("mnt");
        Files.createSymbolicLink(mnt, diskA);
        Files.createSymbolicLink(scripts, mnt.resolve("T"));
        repo = new Python3ScriptRepository(base);

        AtomicBoolean writing = new AtomicBoolean(true);
        Thread writer = new Thread(() -> {
            try {
                while (writing.get()) {
                    Files.writeString(base.resolve("default-python.txt"), Long.toString(System.nanoTime()));
                    Thread.sleep(700);
                }
            } catch (IOException | InterruptedException e) {
                // the test ends it
            }
        }, "steady-writer");
        writer.start();
        try {
            Path tmp = dir.resolve("mnt.new");
            Files.createSymbolicLink(tmp, diskB);
            Files.move(tmp, mnt, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            waitFor(() -> repo.loadScriptByPath("inB") != null, "the re-pointed middle link is followed while the writes go on");
        } finally {
            writing.set(false);
            writer.interrupt();
            writer.join(8000);
        }
    }

    /** r9 finding 3, probe P4: a plain scripts folder replaced by a file while running: a save is refused clearly. */
    @Test
    void aPlainScriptsFolderReplacedByAFileRefusesASaveClearly() throws Exception {
        repo = new Python3ScriptRepository(base);
        Files.delete(scripts);
        Files.writeString(scripts, "not a folder");

        assertThatThrownBy(() -> repo.saveScript("x", "result=1", "", "me", "", "1.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Nothing was saved").hasMessageContaining("is a file, not a folder")
                .hasMessageNotContaining("symbolic link");

        Files.delete(scripts);
        Files.createDirectory(scripts);
        repo.saveScript("y", "result=1", "", "me", "", "1.0", "");
        assertThat(repo.loadScriptByPath("y")).as("a folder again: a save works").isNotNull();
    }

    /** r9 finding 5: a pass the tick starts runs the test hook, as an event pass does, so a test counting passes sees it. */
    @Test
    void aTicksPassRunsThePassHook() throws Exception {
        Path diskA = Files.createDirectories(dir.resolve("diskA").resolve("T")).getParent();
        Path diskB = Files.createDirectories(dir.resolve("diskB").resolve("T")).getParent();
        Files.writeString(diskB.resolve("T").resolve("inB.py"), "result=1");
        Path mnt = dir.resolve("mnt");
        Files.createSymbolicLink(mnt, diskA);
        Files.createSymbolicLink(scripts, mnt.resolve("T"));
        repo = new Python3ScriptRepository(base);

        AtomicInteger passes = new AtomicInteger();
        Runnable[] count = new Runnable[1];
        count[0] = () -> {
            passes.incrementAndGet();
            repo.setDebounceHookForTesting(count[0]);
        };
        repo.setDebounceHookForTesting(count[0]);
        Path tmp = dir.resolve("mnt.new");
        Files.createSymbolicLink(tmp, diskB);
        Files.move(tmp, mnt, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);   // no watch reports it

        waitFor(() -> repo.loadScriptByPath("inB") != null, "the tick's pass ran");
        assertThat(passes.get()).as("passes the hook saw").isEqualTo(1);
    }

    /** r10 finding 1: {@code mv T T.old} lands after a save found the root: the save is refused and makes no stray {@code T}. */
    @Test
    void aSaveDuringATwoRenameSwapMakesNoStrayTarget() throws Exception {
        Path disk = Files.createDirectories(dir.resolve("disk"));
        Path target = Files.createDirectories(disk.resolve("T"));
        Files.writeString(target.resolve("a.py"), "result=1");
        Path next = Files.createDirectories(disk.resolve("T.new"));
        Files.writeString(next.resolve("b.py"), "result=2");
        Path old = disk.resolve("T.old");
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);

        repo.setAfterRootSyncHookForTesting(() -> {
            try {
                Files.move(target, old);   // the deploy's first rename, between the save's root check and its write
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        assertThatThrownBy(() -> repo.saveScript("s0", "result=3", "", "me", "Sub", "1.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Nothing was saved").hasMessageContaining("was moved or removed while saving");
        assertThat(target).as("no stray target folder made").doesNotExist();
        assertThat(old.resolve("Sub")).as("nothing written into the folder renamed away").doesNotExist();

        Files.move(next, target);   // the deploy's second rename
        assertThat(target.resolve("b.py")).as("the second rename put the new folder in place, not inside a stray one").exists();
        waitFor(() -> repo.loadScriptByPath("b") != null, "the swapped-in folder is followed");
    }

    /** r10 finding 1: a plain (not linked) scripts folder that is missing is still made by a save. */
    @Test
    void aSaveMakesAMissingPlainScriptsFolder() throws Exception {
        repo = new Python3ScriptRepository(base);
        Files.delete(scripts);

        repo.saveScript("made", "result=1", "", "me", "Sub", "1.0", "");
        assertThat(scripts.resolve("Sub").resolve("made.py")).exists();
        assertThat(repo.loadScriptByPath("Sub/made")).isNotNull();
    }

    /** r10 finding 2: "was replaced by another folder" only when it was: not for a folder removed, nor for one made by a save. */
    @Test
    void theReplacedLineIsLoggedOnlyForAnotherFolder() throws Exception {
        repo = new Python3ScriptRepository(base);
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            Files.delete(scripts);
            waitFor(() -> captured.toString(StandardCharsets.UTF_8).contains("Reloaded scripts from disk"),
                    "the pass for the removed folder has run");
            repo.saveScript("made", "result=1", "", "me", "", "1.0", "");   // makes the folder again
            assertThat(captured.toString(StandardCharsets.UTF_8))
                    .as("logged for a folder removed, then made").doesNotContain("was replaced by another folder");

            Files.move(scripts, base.resolve("scripts.old"));
            Files.createDirectory(scripts);
            waitFor(() -> captured.toString(StandardCharsets.UTF_8).contains("was replaced by another folder"),
                    "logged for a folder swapped for another");
        } finally {
            System.setErr(err);
        }
    }

    private static void waitFor(BooleanSupplier c, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(c.getAsBoolean()).as(what).isTrue();
    }
}
