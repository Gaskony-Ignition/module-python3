package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code data/python3-integration/scripts} that is itself a symbolic link to a folder (the scripts kept on another disk). The
 * walk does not follow links, so it visited the link as a file: no script was listed at start and none added later was seen.
 */
class ScriptsFolderLinkTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;
    Path base;
    Path scripts;
    Path target;

    @BeforeEach
    void layout() throws Exception {
        base = Files.createDirectories(dir.resolve("python3-integration"));
        scripts = base.resolve("scripts");
        target = Files.createDirectories(dir.resolve("other-disk").resolve("scripts-here"));
        Files.createDirectories(target.resolve("Top"));
        Files.writeString(target.resolve("Top").resolve("first.py"), "result=1");
        Files.writeString(target.resolve("root.py"), "result=2");
    }

    @AfterEach
    void stop() {
        if (repo != null) {
            repo.close();
        }
    }

    @Test
    void theScriptsInALinkedScriptsFolderAreLoadedAtStart() throws Exception {
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);

        assertThat(repo.loadScriptByPath("Top/first")).as("a script in a subfolder of the link's target").isNotNull();
        assertThat(repo.loadScriptByPath("root")).as("a script at the top of the link's target").isNotNull();
        assertThat(repo.getScriptCount()).isEqualTo(2);
    }

    @Test
    void aScriptAddedLaterToALinkedScriptsFolderIsSeen() throws Exception {
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);

        Files.writeString(target.resolve("Top").resolve("later.py"), "result=3");   // out of band: only the watcher sees it
        waitFor(() -> repo.loadScriptByPath("Top/later") != null, "a script added to a subfolder of the target is loaded");
        Files.writeString(target.resolve("top-later.py"), "result=4");
        waitFor(() -> repo.loadScriptByPath("top-later") != null, "a script added to the top of the target is loaded");
    }

    @Test
    void aScriptSavedToALinkedScriptsFolderLandsInTheTargetAndIsListed() throws Exception {
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);

        repo.saveScript("saved", "result=5", "", "me", "Top", "1.0", "");

        assertThat(target.resolve("Top").resolve("saved.py")).exists();
        assertThat(repo.listScripts()).hasSize(3);
    }

    @Test
    void aScriptsFolderReplacedByALinkWhileRunningIsFollowed() throws Exception {
        repo = new Python3ScriptRepository(base);
        Files.writeString(scripts.resolve("before.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("before") != null, "the script in the real folder is loaded");

        Files.move(scripts, dir.resolve("old-scripts"));
        Files.createSymbolicLink(scripts, target);

        waitFor(() -> repo.loadScriptByPath("Top/first") != null && repo.loadScriptByPath("before") == null,
                "the link's scripts replace the old folder's");
        Files.writeString(target.resolve("Top").resolve("later.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("Top/later") != null, "the link's target is watched");
    }

    @Test
    void aScriptsFolderMadeAgainLaterAsALinkIsFollowed() throws Exception {
        repo = new Python3ScriptRepository(base);
        Files.writeString(scripts.resolve("before.py"), "result=1");
        waitFor(() -> repo.loadScriptByPath("before") != null, "the script in the real folder is loaded");
        try (Stream<Path> s = Files.walk(scripts)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
        }
        waitFor(() -> repo.loadScriptByPath("before") == null, "the removed folder's script is dropped");

        Files.createSymbolicLink(scripts, target);

        waitFor(() -> repo.loadScriptByPath("Top/first") != null, "the scripts folder made again as a link is scanned");
        Files.writeString(target.resolve("Top").resolve("later.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("Top/later") != null, "the link's target is watched");
    }

    private static void waitFor(BooleanSupplier c, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (!c.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(c.getAsBoolean()).as(what).isTrue();
    }
}
