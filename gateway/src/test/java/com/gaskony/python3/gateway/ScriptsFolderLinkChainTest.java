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
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Link-chain shapes that no watch reports, and the refusals' wording: the target's parent removed and made again, a link in
 * the middle of the target's path re-pointed, a folder link that points inside the tree, and a scripts link that leads to a
 * file. Review r8 findings 1 to 4.
 */
class ScriptsFolderLinkChainTest {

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
            repo.close();
        }
    }

    /** r8 finding 1: the target removed and the pass run, then its parent removed: making both again is seen, with no save. */
    @Test
    void theTargetsParentRemovedAndMadeAgainIsSeen() throws Exception {
        Path disk = Files.createDirectories(dir.resolve("disk"));
        Path target = Files.createDirectories(disk.resolve("T"));
        Files.writeString(target.resolve("first.py"), "result=1");
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("first")).isNotNull();

        deleteTree(target);
        waitFor(() -> repo.getScriptCount() == 0, "the removed target's scripts are dropped");
        deleteTree(disk);

        Files.createDirectories(target);
        Files.writeString(target.resolve("back.py"), "result=2");
        waitFor(() -> repo.loadScriptByPath("back") != null, "the target and its parent made again are scanned");
        Files.writeString(target.resolve("later.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("later") != null, "and watched");
    }

    /** r8 finding 2: {@code scripts -> mnt/T} with {@code mnt} a link, re-pointed: the new disk's scripts replace the old. */
    @Test
    void aLinkInTheMiddleOfTheTargetsPathRePointedIsFollowed() throws Exception {
        Path diskA = Files.createDirectories(dir.resolve("diskA").resolve("T")).getParent();
        Path diskB = Files.createDirectories(dir.resolve("diskB").resolve("T")).getParent();
        Files.writeString(diskA.resolve("T").resolve("inA.py"), "result=1");
        Files.writeString(diskB.resolve("T").resolve("inB.py"), "result=2");
        Path mnt = dir.resolve("mnt");
        Files.createSymbolicLink(mnt, diskA);
        Files.createSymbolicLink(scripts, mnt.resolve("T"));
        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("inA")).isNotNull();

        Path tmp = dir.resolve("mnt.new");
        Files.createSymbolicLink(tmp, diskB);
        Files.move(tmp, mnt, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

        waitFor(() -> repo.loadScriptByPath("inB") != null && repo.loadScriptByPath("inA") == null,
                "the re-pointed middle link's disk is scanned, with no save");
        Files.writeString(diskB.resolve("T").resolve("later.py"), "result=3");
        waitFor(() -> repo.loadScriptByPath("later") != null, "and watched");
    }

    /** r8 finding 3: a folder link that points inside the tree is refused, and the message does not say it points outside. */
    @Test
    void aSaveIntoAFolderLinkPointingInsideTheTreeIsRefusedTruthfully() throws Exception {
        repo = new Python3ScriptRepository(base);
        Path real = Files.createDirectories(scripts.resolve("Real"));
        Files.createSymbolicLink(scripts.resolve("Alias"), real);

        assertThatThrownBy(() -> repo.saveScript("x", "result=1", "", "me", "Alias", "1.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Nothing was saved").hasMessageContaining("'Alias' is a symbolic link")
                .hasMessageNotContaining("outside");
        assertThat(real.resolve("x.py")).as("nothing written through the link").doesNotExist();
    }

    /** r8 finding 4: a scripts link to a file: one warning at start, a save refused clearly, and picked up once it is a folder. */
    @Test
    void aScriptsLinkToAFileWarnsAtStartAndRefusesASaveClearly() throws Exception {
        Path file = Files.writeString(dir.resolve("afile"), "not a folder");
        Files.createSymbolicLink(scripts, file);

        String log = captureStderr(() -> {
            repo = new Python3ScriptRepository(base);
            assertThatThrownBy(() -> repo.saveScript("x", "result=1", "", "me", "", "1.0", ""))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("Nothing was saved").hasMessageContaining("cannot be followed")
                    .hasMessageContaining("leads to a file");
        });
        assertThat(repo.getScriptCount()).isZero();
        assertThat(log.lines().filter(l -> l.contains(" WARN ") || l.contains(" ERROR ")))
                .as("one warning, in:%n%s", log).hasSize(1)
                .allMatch(l -> l.contains("is a symbolic link that cannot be followed") && l.contains("leads to a file"));

        Files.delete(file);
        Files.createDirectories(file);
        Files.writeString(file.resolve("now.py"), "result=2");
        waitFor(() -> repo.loadScriptByPath("now") != null, "the file replaced by a folder is scanned without a restart");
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
