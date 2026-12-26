package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicBoolean;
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
        while (!(passStarted.get() && watcherIsIn("take")) && System.currentTimeMillis() < deadline) {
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
