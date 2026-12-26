package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Folders moved and renamed by hand, with {@code mv}, while the gateway runs. */
class ScriptWatcherMoveTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;
    Path scripts;

    @BeforeEach
    void open() throws Exception {
        repo = new Python3ScriptRepository(dir);
        scripts = dir.resolve("scripts");
    }

    @AfterEach
    void stop() {
        repo.close();
    }

    @Test
    void aFolderMovedOutOfTheTreeTakesItsScriptsWithIt() throws Exception {
        Path folder = scripts.resolve("Leaving");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("gone.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("Leaving/gone") != null, "the script is loaded");

        Files.move(folder, dir.resolve("elsewhere"));   // a rename: no event for the file inside, unlike rm -rf

        waitFor(() -> repo.loadScriptByPath("Leaving/gone") == null, "the moved-out script is dropped");
    }

    @Test
    void aFolderMadeInARenamedFolderIsWatched() throws Exception {
        Path before = scripts.resolve("RenA");
        Files.createDirectories(before);
        Files.writeString(before.resolve("kept.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("RenA/kept") != null, "the script is loaded");
        Path after = scripts.resolve("RenB");
        Files.move(before, after);
        waitFor(() -> repo.loadScriptByPath("RenB/kept") != null, "the renamed folder's script is loaded");

        // the JDK keeps the renamed folder's old key, which still names RenA: the new subfolder's event resolves to RenA/Sub
        AtomicBoolean passStarted = new AtomicBoolean();
        repo.setDebounceHookForTesting(() -> passStarted.set(true));
        Path sub = after.resolve("Sub");
        Files.createDirectories(sub);
        // the pass for the new subfolder, if one runs, ends before the script below is made (so only a watch on Sub can see it)
        long deadline = System.currentTimeMillis() + 8000;
        while (!(passStarted.get() && watcherIsIdle()) && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        Files.writeString(sub.resolve("deep.py"), "result=2");
        waitFor(() -> repo.loadScriptByPath("RenB/Sub/deep") != null, "a script in the renamed folder's new subfolder is loaded");
    }

    @Test
    void theScriptsFolderRemovedAndMadeAgainIsWatched() throws Exception {
        Path first = scripts.resolve("Top").resolve("first.py");
        Files.createDirectories(first.getParent());
        Files.writeString(first, "result=1");
        waitFor(() -> repo.loadScriptByPath("Top/first") != null, "the script is loaded");

        try (Stream<Path> s = Files.walk(scripts)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
        }
        waitFor(() -> repo.loadScriptByPath("Top/first") == null, "the removed folder's script is dropped");

        Path back = scripts.resolve("Back").resolve("back.py");
        Files.createDirectories(back.getParent());
        Files.writeString(back, "result=2");
        waitFor(() -> repo.loadScriptByPath("Back/back") != null, "a script in the scripts folder made again is loaded");
    }

    @Test
    void aFolderMovedOutOfTheTreeIsNoLongerWatched() throws Exception {
        Path folder = scripts.resolve("Leaving");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("gone.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("Leaving/gone") != null, "the script is loaded");
        Path away = dir.resolve("elsewhere");
        Files.move(folder, away);
        waitFor(() -> repo.loadScriptByPath("Leaving/gone") == null, "the moved-out script is dropped");

        assertNoPassFor(() -> Files.writeString(away.resolve("later.py"), "result=2"), "a change in the moved-out folder");
        Files.writeString(scripts.resolve("still.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("still") != null, "the tree is still watched");
    }

    @Test
    void theScriptsFolderMovedAwayIsNoLongerWatched() throws Exception {
        Files.createDirectories(scripts.resolve("Top"));
        Files.writeString(scripts.resolve("Top").resolve("first.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("Top/first") != null, "the script is loaded");
        Path old = dir.resolve("old-scripts");
        Files.move(scripts, old);
        waitFor(() -> repo.loadScriptByPath("Top/first") == null, "the moved-away folder's script is dropped");
        Files.createDirectories(scripts.resolve("Top"));
        Files.writeString(scripts.resolve("Top").resolve("back.py"), "result=2");
        waitFor(() -> repo.loadScriptByPath("Top/back") != null, "a script in the scripts folder made again is loaded");

        assertNoPassFor(() -> {
            Files.writeString(old.resolve("root.py"), "result=3");
            Files.writeString(old.resolve("Top").resolve("deep.py"), "result=4");
        }, "a change in the moved-away scripts folder");
        Files.writeString(scripts.resolve("Top").resolve("again.py"), "result=5");
        waitFor(() -> repo.loadScriptByPath("Top/again") != null, "the new scripts folder is still watched");
    }

    @Test
    void aFolderMovedOutAndReplacedByOneOfTheSameNameIsNoLongerWatched() throws Exception {
        Path folder = scripts.resolve("Swap");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("old.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("Swap/old") != null, "the script is loaded");
        Path away = dir.resolve("swapped-out");
        // the new folder is made inside the pass, before its keys are checked: the old key's path names a real folder again
        repo.setDebounceHookForTesting(() -> {
            try {
                Files.createDirectories(folder);
                Files.writeString(folder.resolve("new.py"), "result=2");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        Files.move(folder, away);
        waitFor(() -> repo.loadScriptByPath("Swap/new") != null && repo.loadScriptByPath("Swap/old") == null,
                "the new folder's script replaces the old one");

        assertNoPassFor(() -> Files.writeString(away.resolve("later.py"), "result=3"), "a change in the moved-out folder");
        Files.writeString(folder.resolve("newer.py"), "result=4");
        waitFor(() -> repo.loadScriptByPath("Swap/newer") != null, "the new folder of that name is watched");
    }

    @Test
    void aFolderMovedOutAndLeftAsALinkAtItsOldNameIsNoLongerWatched() throws Exception {
        Path folder = scripts.resolve("Linked");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("old.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("Linked/old") != null, "the script is loaded");
        Path away = dir.resolve("linked-out");
        // the link is made inside the pass, before its keys are checked: followed, the old key's path names the same folder
        repo.setDebounceHookForTesting(() -> {
            try {
                Files.createSymbolicLink(folder, away);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        Files.move(folder, away);
        waitFor(() -> repo.loadScriptByPath("Linked/old") == null, "the moved-out script is dropped");
        assertThat(Files.isSymbolicLink(folder)).as("a link is left at the old name").isTrue();

        assertNoPassFor(() -> Files.writeString(away.resolve("later.py"), "result=2"), "a change in the moved-out folder");
        Files.writeString(scripts.resolve("still.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("still") != null, "the tree is still watched");
    }

    interface Change {
        void make() throws Exception;
    }

    /** Waits for the watcher to be idle, makes the change, and checks no pass starts: a watched folder's event starts one at once. */
    private void assertNoPassFor(Change change, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (!watcherIsIdle() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertThat(watcherIsIdle()).as("the watcher is idle").isTrue();
        AtomicInteger passes = new AtomicInteger();
        Runnable[] count = new Runnable[1];
        count[0] = () -> {
            passes.incrementAndGet();
            repo.setDebounceHookForTesting(count[0]);
        };
        repo.setDebounceHookForTesting(count[0]);
        change.make();
        Thread.sleep(2000);
        repo.setDebounceHookForTesting(null);
        assertThat(passes.get()).as("rescans started by " + what).isZero();
    }

    /** Waiting for the next event or tick (the timed poll), not inside a pass (whose drain also polls): one stack snapshot. */
    private static boolean watcherIsIdle() {
        return Thread.getAllStackTraces().entrySet().stream()
                .filter(e -> e.getKey().getName().equals("python3-scripts-watcher"))
                .anyMatch(e -> {
                    List<String> frames = Arrays.stream(e.getValue()).map(StackTraceElement::getMethodName).toList();
                    return frames.contains("poll") && !frames.contains("handle") && !frames.contains("rescan");
                });
    }

    private static boolean watcherIsIn(String method) {
        return Thread.getAllStackTraces().entrySet().stream()
                .anyMatch(e -> e.getKey().getName().equals("python3-scripts-watcher")
                        && Arrays.stream(e.getValue()).anyMatch(f -> f.getMethodName().equals(method)));
    }

    private static void waitFor(BooleanSupplier c, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(c.getAsBoolean()).as(what).isTrue();
    }
}
