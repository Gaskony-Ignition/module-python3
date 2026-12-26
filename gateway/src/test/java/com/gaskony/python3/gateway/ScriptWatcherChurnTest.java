package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Folders are made and removed by people (and by the Live suites, with rm -rf) while the watcher is rescanning the tree.
 * A folder that vanished part-way through a scan used to throw out of the watcher thread and end it: no edit, create or
 * delete made outside the module was noticed again until the module restarted.
 */
class ScriptWatcherChurnTest {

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
    void theWatcherOutlivesFoldersRemovedWhileItScans() throws Exception {
        AtomicReference<Throwable> churnFailed = new AtomicReference<>();
        AtomicReference<Throwable> saveFailed = new AtomicReference<>();
        long until = System.currentTimeMillis() + 4000;
        Thread churn = new Thread(() -> {
            try {
                for (int round = 0; System.currentTimeMillis() < until; round++) {
                    Path top = scripts.resolve("Churn" + (round % 2));
                    for (int i = 0; i < 40; i++) {
                        Path d = top.resolve("d" + i);
                        Files.createDirectories(d);
                        Files.writeString(d.resolve("s.py"), "result=" + i);
                    }
                    deleteTree(top);
                }
            } catch (Throwable t) {
                churnFailed.set(t);
            }
        });
        churn.start();
        // saves rescan the tree on the caller's thread too, so they meet the same vanishing folders
        while (churn.isAlive()) {
            try {
                repo.saveScript("busy", "result=1", "", "me", "Saves", "1.0", "");
            } catch (Throwable t) {
                saveFailed.compareAndSet(null, t);
            }
        }
        churn.join();
        assertThat(churnFailed.get()).as("the churn itself").isNull();
        assertThat(saveFailed.get()).as("a save while folders come and go").isNull();

        // the watcher still notices a file dropped in, and its delete
        Path late = scripts.resolve("After").resolve("late.py");
        Files.createDirectories(late.getParent());
        Files.writeString(late, "result=2");
        waitFor(() -> repo.loadScriptByPath("After/late") != null, "a script dropped in after the churn is loaded");
        Files.delete(late);
        waitFor(() -> repo.loadScriptByPath("After/late") == null, "its delete is noticed");
    }

    @Test
    void aDeleteThatEmptiesAFolderDoesNotRaceASaveIntoIt() throws Exception {
        // each delete empties the shared folder (when the other script is not there) and removes it; a save into it at the
        // same moment must neither fail nor make the delete fail
        AtomicReference<Throwable> failed = new AtomicReference<>();
        long until = System.currentTimeMillis() + 3000;
        Thread[] workers = new Thread[2];
        for (int w = 0; w < workers.length; w++) {
            String name = "racer" + w;
            workers[w] = new Thread(() -> {
                while (System.currentTimeMillis() < until && failed.get() == null) {
                    try {
                        repo.saveScript(name, "result=1", "", "me", "Shared", "1.0", "");
                        repo.deleteScript(name);
                    } catch (Throwable t) {
                        failed.compareAndSet(null, t);
                    }
                }
            });
            workers[w].start();
        }
        for (Thread t : workers) {
            t.join();
        }
        assertThat(failed.get()).as("a save or delete while the other empties the folder").isNull();
    }

    private static void deleteTree(Path top) throws IOException {
        if (!Files.exists(top)) {
            return;
        }
        try (Stream<Path> s = Files.walk(top)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(p);
            }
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
