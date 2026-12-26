package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The linked root renamed away, or swapped, at each step of a save's writes (a test seam runs the deploy's renames there, so
 * no loop is needed): the save is refused with the "Nothing was saved" message, and no script file it wrote is left anywhere.
 * Review r11 finding 1; r12 findings 1, 2 and 5 (the folder check, the path-only writes of Windows and macOS, a move's old
 * copy).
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
        repo.setWithoutHandleForTesting(false);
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
        assertThatThrownBy(() -> {
            at("folders", false);
            Files.move(old, target);   // back, for a second try that names the root
            repo.saveScript("s0", "result=1", "", "me", "Sub", "1.0", "");
        }).hasMessageContaining("(" + target + ") was moved or removed");   // the root, not the save's folder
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

    /** r11 1c, r12 2: a full swap after a move removed the old copy: refused, saying the move was done, never null. */
    @Test
    void aFullSwapAfterAMoveIsRefusedNotReturnedAsNull() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        at("moved", true);
        assertThatThrownBy(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("The script was moved from 'From/mover'").hasMessageContaining("changed while saving");
        assertThat(old.resolve("To").resolve("mover.py")).as("moved, in the folder moved away").exists();
        assertThat(old.resolve("From").resolve("mover.py")).as("its old copy removed there").doesNotExist();
        assertThat(target.resolve("From")).as("the folder swapped in untouched").doesNotExist();
        assertThat(target.resolve("To")).doesNotExist();
    }

    /** r12 2: a full swap after the check and before the old copy is removed: the swapped-in tree's copy is not removed. */
    @Test
    void aFullSwapBeforeTheOldCopyIsRemovedLeavesBothTrees() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        Files.createDirectories(next.resolve("From"));
        Files.writeString(next.resolve("From").resolve("mover.py"), "theirs");
        at("checked", true);
        refused(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"));
        assertThat(target.resolve("From").resolve("mover.py")).as("the swapped-in tree's copy").hasContent("theirs");
        assertThat(old.resolve("From").resolve("mover.py")).as("the old copy, not moved after all").exists();
        assertThat(old.resolve("To").resolve("mover.py")).as("the new copy put back").doesNotExist();
    }

    /** r12 5: the folder swapped in holds the script being saved: the file-key check alone refuses it. */
    @Test
    void aSwapToAFolderHoldingTheSameScriptIsRefused() throws Exception {
        Files.writeString(next.resolve("s0.py"), "theirs");
        Files.writeString(next.resolve("s0.meta.json"), "{\"name\": \"s0\"}");
        at("meta", true);
        refused(() -> repo.saveScript("s0", "result=1", "", "me", "", "1.0", ""));
        assertThat(old.resolve("s0.py")).as("the folder moved away as it was").doesNotExist();
        assertThat(old.resolve("s0.meta.json")).doesNotExist();
        assertThat(target.resolve("s0.py")).as("the folder swapped in untouched").hasContent("theirs");
        assertThat(target.resolve("s0.meta.json")).hasContent("{\"name\": \"s0\"}");
    }

    /**
     * r12 1: with no directory handle (Windows, macOS) the writes go by path: a swap after the first is seen before the second,
     * and the undo does not touch the folder swapped in; the file left is logged.
     */
    @Test
    void withoutAHandleASwapIsNotWrittenIntoNorUndoneInTheNewFolder() throws Exception {
        repo.setWithoutHandleForTesting(true);
        Files.writeString(next.resolve("s0.py"), "theirs");
        at("py", true);
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            refused(() -> repo.saveScript("s0", "result=1", "", "me", "", "1.0", ""));
        } finally {
            System.setErr(err);
        }
        assertThat(target.resolve("s0.py")).as("the folder swapped in: its file not undone").hasContent("theirs");
        assertThat(target.resolve("s0.meta.json")).as("nor written into").doesNotExist();
        assertThat(old.resolve("s0.py")).as("left where it was written").hasContent("result=1");
        assertThat(captured.toString(StandardCharsets.UTF_8)).contains("A refused save left").contains("s0.py");
    }
}
