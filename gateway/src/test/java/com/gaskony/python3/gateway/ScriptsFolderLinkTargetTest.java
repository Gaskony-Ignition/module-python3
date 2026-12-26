package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A scripts folder that is a symbolic link, when what it leads to changes: its target removed and made again, the link
 * re-pointed just before a save, a dangling or looping link (at start and while running), and a folder of the tree that is
 * itself a link. Review r7 findings 1 to 4.
 */
class ScriptsFolderLinkTargetTest {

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
    }

    @AfterEach
    void stop() {
        if (repo != null) {
            repo.setDebounceHookForTesting(null);
            repo.close();
        }
    }

    /** r7 finding 1: the target is removed (its scripts dropped), then made again: it is listed, watched and saved into. */
    @Test
    void aLinksTargetRemovedAndMadeAgainIsListedWatchedAndSavedInto() throws Exception {
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("Top/first")).isNotNull();

        deleteTree(target);
        waitFor(() -> repo.getScriptCount() == 0, "the removed target's scripts are dropped");

        Files.createDirectories(target.resolve("Top"));
        Files.writeString(target.resolve("Top").resolve("again.py"), "result=2");
        waitFor(() -> repo.loadScriptByPath("Top/again") != null, "the target made again is scanned");

        repo.saveScript("saved", "result=3", "", "me", "Top", "1.0", "");
        assertThat(target.resolve("Top").resolve("saved.py")).exists();
        assertThat(repo.loadScriptByPath("Top/saved")).as("a save into the target made again is listed").isNotNull();

        Files.writeString(target.resolve("Top").resolve("later.py"), "result=4");
        waitFor(() -> repo.loadScriptByPath("Top/later") != null, "the target made again is watched");
    }

    /** r7 finding 2: the link re-pointed, and a save before the watcher's pass: written to the new target and listed. */
    @Test
    void aSaveJustAfterTheLinkIsRePointedLandsInTheNewTarget() throws Exception {
        Path other = Files.createDirectories(dir.resolve("second-disk").resolve("scripts-here"));
        Files.writeString(other.resolve("there.py"), "result=1");
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);

        CountDownLatch inPass = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        repo.setDebounceHookForTesting(() -> {
            inPass.countDown();
            try {
                release.await(8, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        Path tmp = base.resolve("scripts.new");
        Files.createSymbolicLink(tmp, other);
        Files.move(tmp, scripts, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        assertThat(inPass.await(8, TimeUnit.SECONDS)).as("the watcher saw the re-point and is held before its pass").isTrue();

        try {
            repo.saveScript("now", "result=2", "", "me", "", "1.0", "");
        } finally {
            release.countDown();
        }
        assertThat(other.resolve("now.py")).as("written to the link's new target").exists();
        assertThat(target.resolve("now.py")).as("not to its old one").doesNotExist();
        assertThat(repo.loadScriptByPath("now")).as("listed as soon as it is saved").isNotNull();
        assertThat(repo.loadScriptByPath("there")).as("the new target's own script is listed with it").isNotNull();
        Files.writeString(other.resolve("after.py"), "result=3");   // seen only by a pass that runs after the held one
        waitFor(() -> repo.loadScriptByPath("after") != null, "the watcher's passes have run");
        assertThat(repo.loadScriptByPath("now")).as("still listed after the watcher's pass").isNotNull();
    }

    /** r7 finding 3: a folder of the tree that is a link to a folder elsewhere: a save there is refused and writes nothing. */
    @Test
    void aSaveIntoAFolderOfTheTreeThatIsALinkIsRefused() throws Exception {
        repo = new Python3ScriptRepository(base);
        Path elsewhere = Files.createDirectories(dir.resolve("elsewhere"));
        Files.createSymbolicLink(scripts.resolve("Inner"), elsewhere);

        assertThatThrownBy(() -> repo.saveScript("x", "result=1", "", "me", "Inner", "1.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Nothing was saved").hasMessageContaining("'Inner' is a symbolic link");
        assertThatThrownBy(() -> repo.saveScript("y", "result=1", "", "me", "Inner/Sub", "1.0", ""))
                .isInstanceOf(IOException.class).hasMessageContaining("'Inner' is a symbolic link");
        assertThat(elsewhere.resolve("x.py")).as("nothing written outside the tree").doesNotExist();
        assertThat(elsewhere.resolve("Sub")).as("no folder made outside the tree").doesNotExist();

        repo.saveScript("z", "result=1", "", "me", "Real", "1.0", "");
        assertThat(repo.loadScriptByPath("Real/z")).as("a save to a real folder still works").isNotNull();
    }

    /** r7 finding 4: a dangling link at start: the repository starts, warns once, refuses a save, then follows the target. */
    @Test
    void aDanglingScriptsLinkAtStartKeepsTheRepositoryAndIsPickedUpLater() throws Exception {
        Path later = dir.resolve("later-disk").resolve("scripts-here");   // not there yet, nor its parent
        Files.createSymbolicLink(scripts, later);

        String log = captureStderr(() -> {
            repo = new Python3ScriptRepository(base);
            assertThatThrownBy(() -> repo.saveScript("x", "result=1", "", "me", "", "1.0", ""))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("Nothing was saved").hasMessageContaining("cannot be followed");
        });
        assertThat(repo.getScriptCount()).isZero();
        assertThat(log.lines().filter(l -> l.contains(" WARN ") || l.contains(" ERROR ")))
                .as("one warning, in:%n%s", log).hasSize(1)
                .allMatch(l -> l.contains("is a symbolic link that cannot be followed"));

        Files.createDirectories(later);
        Files.writeString(later.resolve("arrived.py"), "result=2");
        waitFor(() -> repo.loadScriptByPath("arrived") != null, "the link's target, made later, is scanned without a restart");
        repo.saveScript("saved", "result=3", "", "me", "", "1.0", "");
        assertThat(later.resolve("saved.py")).exists();
        assertThat(repo.loadScriptByPath("saved")).isNotNull();
    }

    /** r7 finding 4: a looping link at start: the repository starts and refuses a save clearly, and mending the loop works. */
    @Test
    void aLoopingScriptsLinkAtStartKeepsTheRepositoryAndIsPickedUpWhenMended() throws Exception {
        Path loop = base.resolve("loop");
        Files.createSymbolicLink(scripts, loop);
        Files.createSymbolicLink(loop, scripts);

        repo = new Python3ScriptRepository(base);
        assertThat(repo.getScriptCount()).isZero();
        assertThatThrownBy(() -> repo.saveScript("x", "result=1", "", "me", "", "1.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Nothing was saved").hasMessageContaining("cannot be followed");

        Path tmp = base.resolve("loop.new");
        Files.createSymbolicLink(tmp, target);
        Files.move(tmp, loop, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        waitFor(() -> repo.loadScriptByPath("Top/first") != null, "the mended link's target is scanned without a restart");
    }

    /** r7 finding 4: a link that starts to loop while the gateway runs: a save is refused with what is wrong, not a raw error. */
    @Test
    void aScriptsLinkThatLoopsWhileRunningRefusesASaveClearly() throws Exception {
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("Top/first")).isNotNull();

        Path loop = base.resolve("loop");
        Files.createSymbolicLink(loop, scripts);
        Path tmp = base.resolve("scripts.new");
        Files.createSymbolicLink(tmp, loop);
        Files.move(tmp, scripts, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

        assertThatThrownBy(() -> repo.saveScript("x", "result=1", "", "me", "", "1.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Nothing was saved").hasMessageContaining("cannot be followed");
        waitFor(() -> repo.getScriptCount() == 0, "the looping link lists nothing");
    }

    private interface Body {
        void run() throws Exception;
    }

    private static String captureStderr(Body body) throws Exception {
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            body.run();
        } finally {
            System.setErr(err);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }

    private static void deleteTree(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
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
