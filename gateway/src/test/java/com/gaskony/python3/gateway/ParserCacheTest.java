package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Jedi's parse cache: parso writes a cache file in place and fails for ever on one cut short, so each Python process has a
 * cache folder of its own and the bridge drops a broken cache and parses again. Runs a real python3.
 */
class ParserCacheTest {

    @TempDir Path dir;

    @AfterEach
    void reset() {
        Python3Executor.setCacheRoot(null);
    }

    @Test
    void eachProcessHasACacheFolderOfItsOwnAndRemovesIt() throws Exception {
        Path root = dir.resolve("jedi-cache");
        Path stale = Files.createDirectories(root.resolve("p-from-an-earlier-run"));
        Python3Executor.setCacheRoot(root);
        assertThat(stale).doesNotExist();

        Python3Executor first = new Python3Executor("python3");
        Python3Executor second = new Python3Executor("python3");
        try {
            Path one = cacheOf(first);
            Path two = cacheOf(second);
            assertThat(one).isNotEqualTo(two).hasParentRaw(root).isDirectory();
            assertThat(two).hasParentRaw(root).isDirectory();
            first.shutdown();
            assertThat(one).doesNotExist();
            assertThat(two).isDirectory();
        } finally {
            first.shutdown();
            second.shutdown();
        }
    }

    private static Path cacheOf(Python3Executor executor) throws Exception {
        Python3Result r = executor.execute("import os\nresult = os.environ.get('PYTHON3_JEDI_CACHE')", Collections.emptyMap());
        assertThat(r.isSuccess()).as(r.getError()).isTrue();
        assertThat(r.getResult()).as("the process was given no cache folder").isNotNull();
        return Path.of(r.getResult().toString());
    }

    /** The bridge against the bundled Jedi, with its cache file for an imported module emptied and then cut in half. */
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
