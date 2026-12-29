package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Jedi's parse cache: parso writes a cache file in place and fails for ever on one cut short, so each Python process slot
 * has a cache folder of its own and the bridge drops a broken cache and parses again. Runs a real python3.
 */
class ParserCacheTest {

    @TempDir Path dir;

    @AfterEach
    void reset() {
        Python3Executor.setCacheRoot(null);
    }

    @Test
    void eachProcessHasACacheFolderOfItsOwn() throws Exception {
        Path root = dir.resolve("jc");
        Path stale = Files.createDirectories(root.resolve("7"));
        Python3Executor.setCacheRoot(root);
        assertThat(stale).doesNotExist();

        Python3Executor first = new Python3Executor("python3");
        Python3Executor second = new Python3Executor("python3");
        try {
            Path one = cacheOf(first);
            Path two = cacheOf(second);
            assertThat(one).isNotEqualTo(two).hasParentRaw(root).isDirectory();
            assertThat(two).hasParentRaw(root).isDirectory();
        } finally {
            first.shutdown();
            second.shutdown();
        }
    }

    /** A process killed for its CPU time is replaced: the replacement starts with what it had parsed. */
    @Test
    void aReplacementProcessReusesItsSlotsFolderAndWhatIsInIt() throws Exception {
        Python3Executor.setCacheRoot(dir.resolve("jc"));
        Python3Executor first = new Python3Executor("python3");
        Python3Executor second = new Python3Executor("python3");
        Python3Executor replacement = null;
        try {
            Path one = cacheOf(first);
            Files.writeString(one.resolve("parsed"), "kept");
            first.shutdown();
            replacement = new Python3Executor("python3");
            assertThat(cacheOf(replacement)).isEqualTo(one);
            assertThat(one.resolve("parsed")).hasContent("kept");
        } finally {
            first.shutdown();
            second.shutdown();
            if (replacement != null) {
                replacement.shutdown();
            }
        }
    }

    @Test
    void aCacheFolderThatCannotBeMadeDoesNotStopTheProcess() throws Exception {
        Path file = Files.writeString(dir.resolve("a-file"), "");   // nothing can be made below a file, by root either
        Python3Executor.setCacheRoot(file.resolve("jc"));
        Python3Executor executor = new Python3Executor("python3");
        try {
            assertThat(executor.isHealthy()).isTrue();
            assertThat(environmentOf(executor)).isNull();
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void aStartThatFailsLeavesNoProcessAndGivesItsSlotBack() throws Exception {
        Python3Executor.setCacheRoot(dir.resolve("jc"));
        Python3Executor before = new Python3Executor("python3");
        Path folder = cacheOf(before);
        before.shutdown();

        Path pid = dir.resolve("pid");
        Path neverReady = Files.writeString(dir.resolve("never-ready.sh"),
                "#!/bin/sh\necho $$ > '" + pid + "'\necho no\nexec sleep 60\n");
        assertThat(neverReady.toFile().setExecutable(true)).isTrue();
        assertThatThrownBy(() -> new Python3Executor(neverReady.toString())).isInstanceOf(IOException.class);
        assertThat(ProcessHandle.of(Long.parseLong(Files.readString(pid).trim())).map(ProcessHandle::isAlive).orElse(false))
                .as("the process that never became ready").isFalse();
        assertThatThrownBy(() -> new Python3Executor(dir.resolve("no-such-python").toString()))
                .isInstanceOf(IOException.class);

        Python3Executor after = new Python3Executor("python3");
        try {
            assertThat(cacheOf(after)).isEqualTo(folder);
        } finally {
            after.shutdown();
        }
    }

    @Test
    void removingTheCacheGoesPastWhatCannotBeDeleted() throws Exception {
        Path root = dir.resolve("jc");
        Path held = Files.writeString(Files.createDirectories(root.resolve("0")).resolve("held"), "");
        Path other = Files.writeString(Files.createDirectories(root.resolve("1")).resolve("other"), "");
        Path last = Files.writeString(root.resolve("0").resolve("last"), "");

        Python3Executor.deleteTree(root, path -> {
            if (path.equals(held)) {
                throw new IOException("held open");
            }
            Files.delete(path);
        });
        assertThat(held).exists();
        assertThat(other).doesNotExist();
        assertThat(last).doesNotExist();

        Python3Executor.setCacheRoot(root);
        assertThat(root).doesNotExist();
    }

    /** A process that dies only once it is waited for, as one just killed does: the slot is free on return. */
    @Test
    void aKilledProcessIsWaitedForBeforeItsSlotIsFreed() {
        StubProcess process = new StubProcess(true);
        AtomicBoolean freed = new AtomicBoolean();
        Python3Executor.onceExited(process, () -> freed.set(true));
        assertThat(process.killed).isTrue();
        assertThat(freed).isTrue();
    }

    /** One that outlives the wait keeps the slot while it lives, and frees it when it goes. */
    @Test
    void aProcessThatOutlivesTheWaitKeepsItsSlotUntilItExits() {
        StubProcess process = new StubProcess(false);
        AtomicBoolean freed = new AtomicBoolean();
        Python3Executor.onceExited(process, () -> freed.set(true));
        assertThat(freed).isFalse();
        process.exit();
        assertThat(freed).isTrue();
    }

    private static final class StubProcess extends Process {
        private final boolean diesWhenWaitedFor;
        private final CompletableFuture<Process> exit = new CompletableFuture<>();
        private boolean alive = true;
        boolean killed;

        StubProcess(boolean diesWhenWaitedFor) {
            this.diesWhenWaitedFor = diesWhenWaitedFor;
        }

        void exit() {
            alive = false;
            exit.complete(this);
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) {
            if (diesWhenWaitedFor) {
                exit();
            }
            return !alive;
        }

        @Override
        public int waitFor() {
            throw new UnsupportedOperationException("an untimed wait");
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public Process destroyForcibly() {
            killed = true;
            return this;
        }

        @Override
        public void destroy() {
            killed = true;
        }

        @Override
        public CompletableFuture<Process> onExit() {
            return exit;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }
    }

    /** Windows allows 259 characters in a path unless told otherwise, and parso only expects to be refused permission. */
    @Test
    void theLongestCachePathFitsUnderTheDefaultWindowsInstall() {
        Path data = Path.of("data");
        String below = data.relativize(Python3Executor.cacheRootIn(data)).toString();
        String hash = "h".repeat(64);   // parso names a file <grammar hash>-<path hash>.pkl, in <CPython-3xx-33>
        String longest = "C:\\Program Files\\Inductive Automation\\Ignition\\data\\" + below + "\\999\\CPython-311-33\\"
                + hash + "-" + hash + ".pkl";
        assertThat(longest.length()).as(longest).isLessThanOrEqualTo(230);   // the rest is for a deeper install folder
    }

    private static Object environmentOf(Python3Executor executor) throws Exception {
        Python3Result r = executor.execute("import os\nresult = os.environ.get('PYTHON3_JEDI_CACHE')", Collections.emptyMap());
        assertThat(r.isSuccess()).as(r.getError()).isTrue();
        return r.getResult();
    }

    private static Path cacheOf(Python3Executor executor) throws Exception {
        Object folder = environmentOf(executor);
        assertThat(folder).as("the process was given no cache folder").isNotNull();
        return Path.of(folder.toString());
    }

    /**
     * The bridge against the bundled Jedi: a writer killed while saving, a cache file emptied or cut in half, and one that
     * cannot be removed.
     */
    @Test
    void completionsComeBackAfterACacheFileIsCutShort() throws Exception {
        Path site = Files.createDirectories(dir.resolve("site"));
        try (DirectoryStream<Path> wheels = Files.newDirectoryStream(
                Path.of("src/main/resources/python-packages/linux-x64"), "{jedi,parso}-*.whl")) {
            for (Path wheel : wheels) {
                unzip(wheel, site);
            }
        }
        Path work = Files.createDirectories(dir.resolve("work"));
        Path log = dir.resolve("check.log");
        Process check = new ProcessBuilder("python3", "src/test/resources/bridge_cache_check.py", site.toString(),
                "src/main/resources/python_bridge.py", work.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        assertThat(check.waitFor(5, TimeUnit.MINUTES)).isTrue();
        assertThat(check.exitValue()).as(Files.readString(log, StandardCharsets.UTF_8)).isZero();
    }

    private static void unzip(Path wheel, Path into) throws IOException {
        try (InputStream in = Files.newInputStream(wheel); ZipInputStream zip = new ZipInputStream(in)) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                Path target = into.resolve(e.getName()).normalize();
                if (!target.startsWith(into)) {
                    throw new IOException("a wheel entry leads outside the folder: " + e.getName());
                }
                if (!e.isDirectory()) {
                    Files.createDirectories(target.getParent());
                    Files.copy(zip, target);
                }
            }
        }
    }
}
