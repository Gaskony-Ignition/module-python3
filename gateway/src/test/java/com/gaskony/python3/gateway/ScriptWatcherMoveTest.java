package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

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

    private static void waitFor(BooleanSupplier c, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(c.getAsBoolean()).as(what).isTrue();
    }
}
