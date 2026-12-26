package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What one watcher pass does when it goes wrong: a pass that throws part-way, and a folder with more changes than its watch
 * key holds (the JDK keeps 512 events a key, then reports an OVERFLOW in place of the rest).
 */
class ScriptWatcherPassTest {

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
    void aCloseThatLandsDuringAPassLogsNoWarning() throws Exception {
        Files.createDirectories(scripts.resolve("Open").resolve("Deeper"));
        Files.writeString(scripts.resolve("Open").resolve("first.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("Open/first") != null, "the script is loaded");

        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            // the module shuts down while the pass registers the tree's folders: the register that follows meets a closed
            // watch service, as a key's cancel does when close() lands between its check and the cancel
            Thread[] watcher = new Thread[1];
            AtomicBoolean closed = new AtomicBoolean();
            repo.setUnreadableForTesting(p -> {
                if (Thread.currentThread().getName().equals("python3-scripts-watcher") && closed.compareAndSet(false, true)) {
                    watcher[0] = Thread.currentThread();
                    repo.close();
                }
                return false;
            });
            Files.writeString(scripts.resolve("Open").resolve("trigger.py"), "result=2");
            waitFor(closed::get, "a pass started and the repository was closed inside it");
            watcher[0].join(8000);
            assertThat(watcher[0].isAlive()).as("the watcher thread ended").isFalse();
        } finally {
            System.setErr(err);
        }
        String log = captured.toString(StandardCharsets.UTF_8);
        assertThat(log.lines().filter(l -> l.contains(" WARN ") || l.contains(" ERROR ")))
                .as("warnings and errors logged at shutdown, in:%n%s", log).isEmpty();
        assertThat(log).as("the close itself is logged").contains("Python3ScriptRepository watcher stopped");
    }

    @Test
    void aPassThatThrowsIsLoggedWithItsStackAndItsFolderIsStillWatched() throws Exception {
        Path folder = scripts.resolve("Thrown");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("first.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("Thrown/first") != null, "a script in the new folder is loaded");

        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            repo.setEventHookForTesting(() -> {
                throw new IllegalStateException("pass broken by the test");
            });
            Files.writeString(folder.resolve("thrown.py"), "result=2");
            // the warning's first line is written before its stack: wait for the stack too, or the log is read part-way
            java.util.regex.Pattern withStack = java.util.regex.Pattern.compile("pass broken by the test\\R\\s+at ");
            waitFor(() -> withStack.matcher(captured.toString(StandardCharsets.UTF_8)).find(), "the failed pass is logged");
        } finally {
            System.setErr(err);
        }
        String log = captured.toString(StandardCharsets.UTF_8);
        assertThat(log).as("the warning carries the stack trace").contains("Script watcher pass failed")
                .containsPattern("pass broken by the test\\R\\s+at ");

        // the folder whose pass failed is still watched
        Files.writeString(folder.resolve("later.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("Thrown/later") != null, "a script dropped in after the failed pass is loaded");
    }

    @Test
    void aFolderWhoseEventsOverflowIsRescanned() throws Exception {
        Path flood = scripts.resolve("Flood");
        Files.createDirectories(flood);
        Files.writeString(flood.resolve("probe.py"), "result=0");
        waitFor(() -> repo.loadScriptByPath("Flood/probe") != null, "the flood folder is watched");

        // A named pipe saved as a script holds the watcher inside a rescan, after the rescan has listed the tree: what is made
        // in that time is not in the scan, and only the events queued for it can bring it in. Nothing is ever written to the
        // pipe; each read ends when the writer below closes it.
        Path pipe = scripts.resolve("slow.py");
        Process mk = new ProcessBuilder("mkfifo", pipe.toString()).inheritIO().start();
        assertThat(mk.waitFor()).as("mkfifo").isZero();
        waitFor(() -> watcherIsIn("readScriptFile"), "the watcher reading the pipe");

        // more changes than one key holds; the script made last is among those the OVERFLOW stands for
        for (int i = 0; i < 600; i++) {
            Files.createFile(flood.resolve("n" + i + ".txt"));
        }
        Files.writeString(flood.resolve("late.py"), "result=1");

        AtomicBoolean done = new AtomicBoolean();
        Thread writer = new Thread(() -> {
            while (!done.get()) {
                try (FileOutputStream w = new FileOutputStream(pipe.toFile())) {
                    // opened and closed with nothing written: the read sees an empty file
                } catch (Exception e) {
                    return;
                }
            }
        });
        writer.setDaemon(true);
        writer.start();
        try {
            waitFor(() -> repo.loadScriptByPath("Flood/late") != null, "a script lost in an overflow is loaded by the rescan");
        } finally {
            repo.close();
            done.set(true);
            new RandomAccessFile(pipe.toFile(), "rw").close();   // frees a writer waiting for a reader; never blocks itself
            writer.join(5000);
        }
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
