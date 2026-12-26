package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The linked root renamed away, or swapped, at each step of a save's writes (a test seam runs the deploy's renames there, so
 * no loop is needed): the save is refused with the "Nothing was saved" message, and no script file it wrote is left anywhere.
 * Review r11 finding 1.
 */
class ScriptsFolderSaveRaceTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;
    Path scripts;
    Path target;
    Path old;
    Path next;

    @BeforeEach
    void layout() throws Exception {
        Path base = Files.createDirectories(dir.resolve("python3-integration"));
        scripts = base.resolve("scripts");
        Path disk = Files.createDirectories(dir.resolve("disk"));
        target = Files.createDirectories(disk.resolve("T"));
        old = disk.resolve("T.old");
        next = Files.createDirectories(disk.resolve("T.new"));
        Files.writeString(next.resolve("b.py"), "result=2");
        Files.createSymbolicLink(scripts, target);
        repo = new Python3ScriptRepository(base);
    }

    @AfterEach
    void stop() {
        repo.setSaveStepHookForTesting(null);
        repo.close();
    }

    private void at(String step, boolean swap) {
        repo.setSaveStepHookForTesting(s -> {
            if (!s.equals(step)) {
                return;
            }
            repo.setSaveStepHookForTesting(null);
            try {
                Files.move(target, old);
                if (swap) {
                    Files.move(next, target);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private static void refused(org.assertj.core.api.ThrowableAssert.ThrowingCallable save) {
        assertThatThrownBy(save).isInstanceOf(IOException.class).isNotInstanceOf(NoSuchFileException.class)
                .hasMessageContaining("Nothing was saved").hasMessageContaining("was moved or removed while saving");
    }

    /** r11 1a: renamed away after the folder step: the clear refusal, not a bare NoSuchFileException. */
    @Test
    void theRootRenamedAwayAfterTheFolderStepIsRefusedClearly() throws Exception {
        at("folders", false);
        refused(() -> repo.saveScript("s0", "result=1", "", "me", "Sub", "1.0", ""));
        assertThat(old.resolve("Sub").resolve("s0.py")).doesNotExist();
        assertThat(old.resolve("Sub").resolve("s0.meta.json")).doesNotExist();
    }

    /** r11 1b: renamed away between the .py and the .meta.json: no split save, and an existing script's files are as they were. */
    @Test
    void theRootRenamedAwayBetweenTheTwoWritesLeavesTheScriptAsItWas() throws Exception {
        repo.saveScript("keep", "result='old'", "the old one", "me", "", "1.0", "");
        String code = Files.readString(target.resolve("keep.py"));
        String meta = Files.readString(target.resolve("keep.meta.json"));

        at("py", false);
        refused(() -> repo.saveScript("keep", "result='new'", "the new one", "me", "", "2.0", ""));
        assertThat(old.resolve("keep.py")).as("its code put back").hasContent(code);
        assertThat(old.resolve("keep.meta.json")).as("its sidecar unchanged").hasContent(meta);
    }

    /** r11 1c: a full swap during the writes: refused (not success with nothing listed), and nothing left in either folder. */
    @Test
    void aFullSwapDuringTheWritesIsRefusedAndLeavesNothing() throws Exception {
        at("meta", true);
        refused(() -> repo.saveScript("s0", "result=1", "", "me", "", "1.0", ""));
        assertThat(old.resolve("s0.py")).doesNotExist();
        assertThat(old.resolve("s0.meta.json")).doesNotExist();
        assertThat(target.resolve("s0.py")).doesNotExist();
        assertThat(target.resolve("s0.meta.json")).doesNotExist();
        assertThat(repo.loadScriptByPath("b")).as("the swapped-in folder is listed").isNotNull();
    }

    /** r11 1c: a full swap after a move removed the old copy: refused, never a null result for the caller. */
    @Test
    void aFullSwapAfterAMoveIsRefusedNotReturnedAsNull() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        at("moved", true);
        refused(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"));
    }
}
