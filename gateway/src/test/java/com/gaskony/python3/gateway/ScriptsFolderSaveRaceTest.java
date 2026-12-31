package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.common.gson.JsonParser;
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
import java.nio.file.attribute.FileTime;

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
        repo.setNoFileKeyForTesting(false);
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

    private interface Step {
        void run() throws IOException;
    }

    /** Runs {@code step} once, at the save's step of that name. */
    private void on(String name, Step step) {
        repo.setSaveStepHookForTesting(s -> {
            if (!s.equals(name)) {
                return;
            }
            repo.setSaveStepHookForTesting(null);
            try {
                step.run();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private static Object created(Path p) throws IOException {
        return Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes.class,
                java.nio.file.LinkOption.NOFOLLOW_LINKS).creationTime();
    }

    private static void deleteTree(Path root) throws IOException {
        try (var w = Files.walk(root)) {
            for (Path p : (Iterable<Path>) w.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
        }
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

    /** r16 5: the save's folder removed part-way: the write-back finds nothing, which is not an undo, and the caller is told. */
    @Test
    void aWriteBackThatFindsNothingIsNotCountedAsUndone() throws Exception {
        repo.saveScript("keep", "result='old'", "", "me", "Sub", "1.0", "");
        on("py", () -> deleteTree(target.resolve("Sub")));
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "Sub", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("putting back what it wrote failed too: keep.py in an unknown state");
    }

    /** r15 5: the save fails and its own undo fails too: the caller is told the save is split, and which file is left. */
    @Test
    void aSaveWhoseUndoFailsSaysWhichFilesAreLeft() throws Exception {
        repo.saveScript("keep", "result='old'", "", "me", "", "1.0", "");
        on("py", () -> {
            // the sidecar cannot be written, and the .py cannot be put back: folders are in their places
            Files.delete(target.resolve("keep.meta.json"));
            Files.createDirectories(target.resolve("keep.meta.json").resolve("in-the-way"));
            Files.delete(target.resolve("keep.py"));
            Files.createDirectories(target.resolve("keep.py").resolve("in-the-way"));
        });
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("putting back what it wrote failed too: keep.py in an unknown state (in " + target + ")")
                .hasCauseInstanceOf(IOException.class);
    }

    /** Readable and not writable for any user, root included: the kernel refuses a write to a read-only sysfs file. */
    private static final Path UNWRITABLE = Path.of("/sys/devices/system/cpu/online");

    private void replaceWithUnwritable(String name) throws IOException {
        Files.delete(target.resolve(name));
        Files.createSymbolicLink(target.resolve(name), UNWRITABLE);
    }

    /** GAS-639: a file the save could not open was never written, and the message says that, not "left as written". */
    @Test
    void aFileTheSaveCannotOpenIsSaidToBeNeverWritten() throws Exception {
        repo.saveScript("keep", "result='old'", "", "me", "", "1.0", "");
        on("py", () -> replaceWithUnwritable("keep.meta.json"));
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("keep.meta.json was never written, and keep.py was put back.")
                .hasMessageNotContaining("left as written");
        assertThat(target.resolve("keep.py")).hasContent("result='old'");
    }

    /** GAS-639: the undo cannot open a file that still holds what the save wrote: that one is left as written. */
    @Test
    void aFailedUndoTellsAFileLeftAsWrittenFromOneNeverWritten() throws Exception {
        String code = Files.readString(UNWRITABLE);   // so the file the undo cannot open reads as what the save wrote
        repo.saveScript("keep", "result='old'", "", "me", "", "1.0", "");
        on("py", () -> {
            replaceWithUnwritable("keep.meta.json");
            replaceWithUnwritable("keep.py");
        });
        assertThatThrownBy(() -> repo.saveScript("keep", code, "", "me", "", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("putting back what it wrote failed too: keep.py left as written (in " + target
                        + "); keep.meta.json was never written.");
    }

    /** A sidecar that cannot even be read was never written either: it is named, not left out. */
    @Test
    void aSidecarThatCannotBeReadIsSaidToBeNeverWritten() throws Exception {
        repo.saveScript("keep", "result='old'", "", "me", "", "1.0", "");
        on("py", () -> {
            Files.delete(target.resolve("keep.meta.json"));
            // write-only in sysfs: the kernel refuses a read, root's included
            Files.createSymbolicLink(target.resolve("keep.meta.json"), Path.of("/sys/bus/platform/drivers_probe"));
        });
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("keep.meta.json was never written, and keep.py was put back.");
        assertThat(target.resolve("keep.py")).hasContent("result='old'");
    }

    /** A new script's undo removes its file: the message says removed, not put back. */
    @Test
    void aNewScriptsUndoIsSaidToRemoveItAgain() throws Exception {
        on("py", () -> Files.createDirectories(target.resolve("fresh.meta.json").resolve("in-the-way")));
        assertThatThrownBy(() -> repo.saveScript("fresh", "result=1", "", "me", "", "1.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("fresh.meta.json was never written, and fresh.py was removed again.");
        assertThat(target.resolve("fresh.py")).doesNotExist();
    }

    /** The undo cannot write a file that already holds its old content again. */
    @Test
    void aFileTheUndoCannotWriteThatHoldsItsOldContentIsSaidToBeAsItWas() throws Exception {
        String old = Files.readString(UNWRITABLE);   // so the file the undo cannot open reads as it did before the save
        repo.saveScript("keep", old, "", "me", "", "1.0", "");
        on("py", () -> {
            replaceWithUnwritable("keep.meta.json");
            replaceWithUnwritable("keep.py");
        });
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("putting back what it wrote failed too: keep.py as it was before (in " + target + ")");
    }

    /** A case-only rename whose write fails gives the script and its folder their old spellings back. */
    @Test
    void aFailedCaseOnlyRenameKeepsTheOldSpellings() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        on("py", () -> {
            Path meta = target.resolve("Alpha").resolve("Report.meta.json");
            Files.delete(meta);
            Files.createDirectories(meta.resolve("in-the-way"));
        });
        assertThatThrownBy(() -> repo.saveScript("Report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .isInstanceOf(IOException.class);
        assertThat(entries(target)).containsExactly("alpha");
        assertThat(entries(target.resolve("alpha"))).containsExactly("report.meta.json", "report.py");
        assertThat(target.resolve("alpha").resolve("report.py")).hasContent("result='old'");
    }

    /** A failure between the folder's case rename and the first write still gives the folder its old spelling back. */
    @Test
    void aFailureRightAfterTheFolderRenameKeepsTheOldSpelling() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        repo.setSaveStepHookForTesting(step -> {
            if (step.equals("renamed")) {
                repo.setSaveStepHookForTesting(null);
                ScriptsFolderSaveRaceTest.<RuntimeException>sneakyThrow(new IOException("injected after the rename"));
            }
        });
        assertThatThrownBy(() -> repo.saveScript("report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .isInstanceOf(IOException.class)
                .hasMessage("injected after the rename");
        assertThat(entries(target)).containsExactly("alpha");
        assertThat(target.resolve("alpha").resolve("report.py")).hasContent("result='old'");
    }

    /** A name that cannot be given back is said to be so: never "put back" alone while the new spelling is there. */
    @Test
    void aNameThatCannotBeRenamedBackIsSaidToKeepItsNewSpelling() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        on("py", () -> {
            Path folder = target.resolve("Alpha");
            Files.delete(folder.resolve("Report.meta.json"));
            Files.createDirectories(folder.resolve("Report.meta.json").resolve("in-the-way"));
            Files.writeString(folder.resolve("report.py"), "result='someone else'");   // takes the old name
        });
        assertThatThrownBy(() -> repo.saveScript("Report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Report.py was put back")
                .hasMessageEndingWith("The case change was not all undone: Report.py was not renamed back to report.py.");
    }

    /** Two folders made into one by a case change stay one when the save fails, and the caller is told. */
    @Test
    void aFailedSaveThatMergedTwoFoldersSaysTheyStayMerged() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        Files.writeString(Files.createDirectories(target.resolve("Alpha")).resolve("notes.txt"), "kept");
        on("py", () -> {
            Path meta = target.resolve("Alpha").resolve("report.meta.json");
            Files.delete(meta);
            Files.createDirectories(meta.resolve("in-the-way"));
        });
        assertThatThrownBy(() -> repo.saveScript("report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .isInstanceOf(IOException.class)
                .hasMessageEndingWith("The case change was not all undone: folders alpha and Alpha stay merged as Alpha.");
        assertThat(entries(target)).containsExactly("Alpha");
    }

    /** A folder rename goes through a temporary name: a failure between its two moves leaves none behind. */
    @Test
    void aFolderRenameThatFailsHalfwayLeavesNoTemporaryName() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        on("halfway", () -> Files.createDirectories(target.resolve("Alpha").resolve("in-the-way")));
        assertThatThrownBy(() -> repo.saveScript("report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .isInstanceOf(IOException.class);
        assertThat(entries(target)).containsExactly("Alpha", "alpha");
        assertThat(entries(target.resolve("alpha"))).containsExactly("report.meta.json", "report.py");
    }

    /** A merge of two folders that stops partway, with an unchecked exception, is put back. */
    @Test
    void aMergeThatStopsPartwayIsPutBack() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        repo.saveScript("other", "result=2", "", "me", "alpha", "1.0", "");
        Files.writeString(Files.createDirectories(target.resolve("Alpha")).resolve("notes.txt"), "kept");
        repo.setSaveStepHookForTesting(step -> {
            if (step.equals("merging")) {
                repo.setSaveStepHookForTesting(null);
                throw new ScriptConflictException("injected partway");
            }
        });
        assertThatThrownBy(() -> repo.saveScript("report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .isInstanceOf(ScriptConflictException.class)
                .hasMessage("injected partway");
        assertThat(entries(target.resolve("alpha")))
                .containsExactly("other.meta.json", "other.py", "report.meta.json", "report.py");
        assertThat(entries(target.resolve("Alpha"))).containsExactly("notes.txt");
    }

    /** The tree swapped after the folder rename: nothing in the tree now there is renamed. */
    @Test
    void aTreeSwappedAfterTheFolderRenameIsNotRenamedIn() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        Files.createDirectories(next.resolve("Alpha"));
        repo.setSaveStepHookForTesting(step -> {
            if (!step.equals("renamed")) {
                return;
            }
            repo.setSaveStepHookForTesting(null);
            try {
                Files.move(target, old);
                Files.move(next, target);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            ScriptsFolderSaveRaceTest.<RuntimeException>sneakyThrow(new IOException("injected after the swap"));
        });
        assertThatThrownBy(() -> repo.saveScript("report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .isInstanceOf(IOException.class)
                .hasMessageEndingWith("The case change was not all undone: Alpha was not renamed back to alpha.");
        assertThat(entries(target)).containsExactly("Alpha", "b.py");
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneakyThrow(Throwable t) throws T {
        throw (T) t;
    }

    private static java.util.List<String> entries(Path folder) throws IOException {
        try (var list = Files.list(folder)) {
            return list.map(p -> p.getFileName().toString()).sorted().collect(java.util.stream.Collectors.toList());
        }
    }

    /** r14 3, probe N2: only the script's own folder renamed, by path: the message names that folder, and the cause. */
    @Test
    void withoutAHandleTheNotUndoneMessageNamesTheFolderThatChanged() throws Exception {
        repo.setWithoutHandleForTesting(true);
        repo.saveScript("keep", "result='old'", "", "me", "Sub", "1.0", "");
        on("py", () -> Files.move(target.resolve("Sub"), target.resolve("Sub2")));
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "Sub", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("(the folder " + target.resolve("Sub") + " changed while saving)")
                .hasMessageNotContaining("scripts folder")
                .hasCauseInstanceOf(NoSuchFileException.class);
        assertThat(target.resolve("Sub2").resolve("keep.py")).as("left as written, where the message says").hasContent("result='new'");
    }

    /** r13 2, probe P2: as on Windows (no file key, no handle): a swap is told by the creation time, and refused. */
    @Test
    void withNoFileKeyASwapIsToldByTheCreationTime() throws Exception {
        repo.setWithoutHandleForTesting(true);
        repo.setNoFileKeyForTesting(true);
        // a deploy makes T.new long after T; made in the same instant here, the two would share a creation time
        while (created(next).equals(created(target))) {
            Files.delete(next.resolve("b.py"));
            Files.delete(next);
            Files.createDirectory(next);
            Files.writeString(next.resolve("b.py"), "result=2");
        }
        Files.writeString(next.resolve("s0.py"), "deployed");
        at("py", true);
        assertThatThrownBy(() -> repo.saveScript("s0", "result=1", "", "me", "", "1.0", ""))
                .isInstanceOf(IOException.class).hasMessageContaining("could not be put back");
        assertThat(target.resolve("s0.py")).as("the folder swapped in: its file untouched").hasContent("deployed");
        assertThat(target.resolve("s0.meta.json")).as("nor written into").doesNotExist();
        assertThat(old.resolve("s0.py")).as("left where it was written").hasContent("result=1");
    }

    /** r13 1, probe P1: as on Windows, a sidecar write that fails with no swap is undone: no new .py with the old sidecar. */
    @Test
    void withNoFileKeyAFailedSidecarWriteIsUndone() throws Exception {
        repo.setWithoutHandleForTesting(true);
        repo.setNoFileKeyForTesting(true);
        repo.saveScript("keep", "result='old'", "", "me", "", "1.0", "");
        on("py", () -> {
            // the sidecar cannot be written: a folder is in its place
            Files.delete(target.resolve("keep.meta.json"));
            Files.createDirectories(target.resolve("keep.meta.json").resolve("in-the-way"));
        });
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "", "2.0", ""))
                .isInstanceOf(IOException.class);
        assertThat(target.resolve("keep.py")).as("its code put back").hasContent("result='old'");
    }

    /** r13 3, probe P4: the old copy's sidecar cannot be removed after its .py was: the new copy stays, and the message says so. */
    @Test
    void aMoveWhoseOldSidecarCannotBeRemovedKeepsTheNewCopy() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        on("checked", () -> {
            Files.delete(target.resolve("From").resolve("mover.meta.json"));
            Files.createDirectories(target.resolve("From").resolve("mover.meta.json").resolve("in-the-way"));
        });
        assertThatThrownBy(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("The script was moved from 'From/mover', but the old copy's mover.meta.json could not be removed");
        assertThat(target.resolve("To").resolve("mover.py")).as("the new copy kept").exists();
        assertThat(target.resolve("From").resolve("mover.py")).as("the old copy's script removed").doesNotExist();
        assertThat(repo.loadScriptByPath("To/mover")).isNotNull();
    }

    /** r13 3: the old folder cannot be removed after the move (a file made in it meanwhile): the move stands. */
    @Test
    void aMoveWhoseOldFolderCannotBeRemovedStands() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        on("emptying", () -> Files.writeString(target.resolve("From").resolve("late.txt"), "made meanwhile"));
        repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover");
        assertThat(repo.loadScriptByPath("To/mover")).as("moved").isNotNull();
        assertThat(target.resolve("To").resolve("mover.py")).exists();
        assertThat(target.resolve("From").resolve("late.txt")).as("the old folder left, with what was made in it").exists();
    }

    /** GAS-639: a folder that cannot be read once a script's files are deleted does not fail the delete. */
    @Test
    void aDeleteWhoseFolderCannotBeListedStillSucceedsAndReloads() throws Exception {
        repo.saveScript("gone", "result=1", "", "me", "From", "1.0", "");
        on("emptying", () -> {
            throw new UncheckedIOException(new IOException("injected read error"));
        });
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            assertThat(repo.deleteScript("From/gone")).isTrue();
        } finally {
            System.setErr(err);
        }
        assertThat(target.resolve("From").resolve("gone.py")).doesNotExist();
        assertThat(repo.exists("From/gone")).as("reloaded").isFalse();
        assertThat(captured.toString(StandardCharsets.UTF_8)).contains("WARN")
                .contains("could not tidy up its folder " + target.resolve("From"));
    }

    /** GAS-639: the same when the emptied folder cannot be removed. */
    @Test
    void aDeleteWhoseFolderCannotBeRemovedStillSucceeds() throws Exception {
        repo.saveScript("gone", "result=1", "", "me", "From", "1.0", "");
        on("emptying", () -> Files.writeString(target.resolve("From").resolve("late.txt"), "made meanwhile"));
        assertThat(repo.deleteScript("From/gone")).isTrue();
        assertThat(repo.exists("From/gone")).as("reloaded").isFalse();
        assertThat(target.resolve("From").resolve("late.txt")).exists();
    }

    /** A script file in F that is a link, and another tree's F swapped in at {@code step} of the next save. */
    private Refused linkedThenSwapped(boolean withoutHandle, String file, String step) throws Exception {
        repo.setWithoutHandleForTesting(withoutHandle);
        repo.saveScript("keep", "result='old'", "", "me", "F" + withoutHandle, "1.0", "");
        Path folder = target.resolve("F" + withoutHandle);
        Path linked = Files.createDirectories(dir.resolve("else" + withoutHandle)).resolve(file);
        Files.move(folder.resolve(file), linked);
        Files.createSymbolicLink(folder.resolve(file), linked);
        Path other = Files.createDirectories(dir.resolve("next" + withoutHandle));
        Files.writeString(other.resolve("keep.py"), "NEW TREE PY");
        Files.writeString(other.resolve("keep.meta.json"), "NEW TREE META");
        on(step, () -> {
            Files.move(folder, dir.resolve("F.old" + withoutHandle));
            Files.move(other, folder);
        });
        Throwable refused = org.assertj.core.api.Assertions.catchThrowable(
                () -> repo.saveScript("keep", "result='new'", "", "me", "F" + withoutHandle, "2.0", ""));
        assertThat(refused).isInstanceOf(IOException.class);
        assertThat(folder.resolve("keep.py")).hasContent("NEW TREE PY");
        assertThat(folder.resolve("keep.meta.json")).hasContent("NEW TREE META");
        return new Refused(linked, refused.getMessage());
    }

    private record Refused(Path linked, String said) { }

    /** GAS-639: a linked file is followed from the folder held, never to what the path leads to by then. */
    @Test
    void aLinkedFileInASwappedInFolderIsNeverWritten() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            Path linked = linkedThenSwapped(withoutHandle, "keep.meta.json", "py").linked();
            assertThat(Files.readString(linked)).contains("\"1.0\"");
        }
    }

    /**
     * And the undo of a linked file already written does not follow the path either: through the held folder it puts the
     * old content back; by path it cannot, and says where the link led.
     */
    @Test
    void theUndoOfALinkedFileDoesNotWriteIntoASwappedInFolder() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            Refused refused = linkedThenSwapped(withoutHandle, "keep.py", "meta");
            assertThat(refused.linked()).hasContent(withoutHandle ? "result='new'" : "result='old'");
            if (withoutHandle) {
                assertThat(refused.said()).contains("keep.py (a link to " + refused.linked() + ")");
            }
        }
    }

    /** GAS-639: a .py link whose target is missing is not saved through: the save says so and makes nothing. */
    @Test
    void aSaveThroughALinkToAMissingFileIsRefused() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            repo.setWithoutHandleForTesting(withoutHandle);
            String name = "broken" + withoutHandle;
            Path missing = dir.resolve("missing" + withoutHandle + ".py");
            Path link = Files.createSymbolicLink(target.resolve(name + ".py"), missing);
            assertThatThrownBy(() -> repo.saveScript(name, "result=1", "", "me", "", "1.0", ""))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining(name + ".py is a link to a missing file: repair or remove it")
                    .hasMessageContaining(name + ".py was never written");
            assertThat(link).isSymbolicLink();
            assertThat(missing).doesNotExist();
            assertThat(target.resolve(name + ".meta.json")).doesNotExist();
        }
    }

    /**
     * GAS-639: a writable script in a read-only folder is still saved: the save writes the two files in place and makes,
     * removes and renames nothing in the folder. The permission stops an ordinary user only, so the folder's modification
     * time, which any such change moves whoever makes it, is checked too.
     */
    @Test
    void aScriptInAReadOnlyFolderIsStillSaved() throws Exception {
        repo.saveScript("kept", "result='old'", "", "me", "Locked", "1.0", "");
        Path folder = target.resolve("Locked");
        FileTime longAgo = FileTime.fromMillis(0);
        Files.setLastModifiedTime(folder, longAgo);
        assertThat(folder.toFile().setWritable(false)).isTrue();
        try {
            repo.saveScript("kept", "result='new'", "", "me", "Locked", "2.0", "");
        } finally {
            folder.toFile().setWritable(true);
        }
        assertThat(folder.resolve("kept.py")).hasContent("result='new'");
        assertThat(entries(folder)).containsExactlyInAnyOrder("kept.py", "kept.meta.json");
        String meta = Files.readString(folder.resolve("kept.meta.json"));
        assertThat(JsonParser.parseString(meta).getAsJsonObject().get("version").getAsString())
                .as("the metadata was written").isEqualTo("2.0");
        assertThat(Files.getLastModifiedTime(folder)).as("nothing made, removed or renamed in the folder").isEqualTo(longAgo);
    }

    /** A listing that fails after a delete neither fails it nor replaces what it had to say. */
    @Test
    void aFailedReloadDoesNotFailADelete() throws Exception {
        repo.saveScript("gone", "result=1", "", "me", "", "1.0", "");
        boolean[] reached = new boolean[1];
        on("relisting", () -> {
            reached[0] = true;
            throw new UncheckedIOException(new IOException("injected listing error"));
        });
        assertThat(repo.deleteScript("gone")).isTrue();
        assertThat(reached[0]).as("the listing was tried").isTrue();
    }

    /** GAS-639: the .py is the script. A sidecar that will not go is named, and the script is deleted. */
    @Test
    void aDeleteWhoseSidecarCannotBeRemovedSaysTheScriptIsDeleted() throws Exception {
        repo.saveScript("gone", "result=1", "", "me", "From", "1.0", "");
        Path meta = target.resolve("From").resolve("gone.meta.json");
        on("deleting", () -> {
            Files.delete(meta);
            Files.createDirectories(meta.resolve("in-the-way"));
        });
        assertThatThrownBy(() -> repo.deleteScript("From/gone")).isInstanceOf(IOException.class)
                .hasMessageContaining("The script 'From/gone' was deleted, but " + meta + " could not be removed");
        assertThat(target.resolve("From").resolve("gone.py")).doesNotExist();
        assertThat(repo.exists("From/gone")).as("reloaded").isFalse();
    }

    /** A .py that will not go is a failed delete, and nothing says otherwise. */
    @Test
    void aDeleteWhosePyCannotBeRemovedFails() throws Exception {
        repo.saveScript("kept", "result=1", "", "me", "", "1.0", "");
        on("deleting", () -> {
            Files.delete(target.resolve("kept.py"));
            Files.createDirectories(target.resolve("kept.py").resolve("in-the-way"));
        });
        assertThatThrownBy(() -> repo.deleteScript("kept")).isInstanceOf(IOException.class)
                .hasMessageNotContaining("was deleted");
        assertThat(target.resolve("kept.meta.json")).exists();
    }

    /** GAS-639: a runtime throw while giving one name back leaves the others still given back, and the first error told. */
    @Test
    void aRuntimeThrowWhileUndoingACaseRenameUndoesTheRest() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        int[] undoing = new int[1];
        repo.setSaveStepHookForTesting(step -> {
            if (step.equals("py")) {
                throw new IllegalStateException("the save failed here");
            }
            if (step.equals("undoing") && undoing[0]++ == 0) {
                throw new UncheckedIOException(new IOException("injected read error"));
            }
        });
        assertThatThrownBy(() -> repo.saveScript("Report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"))
                .hasMessageContaining("the save failed here")
                .hasMessageContaining("The case change was not all undone: Report.meta.json was not renamed back to report.meta.json.");
        assertThat(entries(target)).containsExactly("alpha");
        assertThat(entries(target.resolve("alpha"))).containsExactly("Report.meta.json", "report.py");
        assertThat(repo.loadScriptByPath("alpha/report").getCode()).as("reloaded").isEqualTo("result='old'");
    }

    /** GAS-639: a failure listing the scripts after a move does not replace the message saying it moved. */
    @Test
    void aFailedReloadDoesNotReplaceTheMovedMessage() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        repo.setSaveStepHookForTesting(step -> {
            try {
                if (step.equals("checked")) {
                    Files.delete(target.resolve("From").resolve("mover.meta.json"));
                    Files.createDirectories(target.resolve("From").resolve("mover.meta.json").resolve("in-the-way"));
                } else if (step.equals("relisting")) {
                    throw new IllegalStateException("injected while listing");
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        assertThatThrownBy(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"))
                .isInstanceOf(IOException.class).hasMessageContaining("The script was moved from 'From/mover'");
    }

    /** A script file that is a link stays one, and its target gets the new content. */
    @Test
    void aLinkedScriptFileStaysALinkAndItsTargetIsWritten() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            repo.setWithoutHandleForTesting(withoutHandle);
            String name = "linked" + withoutHandle;
            repo.saveScript(name, "result='old'", "", "me", "", "1.0", "");
            Path elsewhere = Files.createDirectories(dir.resolve("elsewhere" + withoutHandle)).resolve("real.py");
            Files.move(target.resolve(name + ".py"), elsewhere);
            Files.createSymbolicLink(target.resolve(name + ".py"), elsewhere);
            repo.saveScript(name, "result='new'", "", "me", "", "2.0", "");
            assertThat(target.resolve(name + ".py")).isSymbolicLink();
            assertThat(elsewhere).hasContent("result='new'");
        }
    }

    /** GAS-639: a runtime throw once the old .py is gone (a listing's read error) never undoes the new copy. */
    @Test
    void aRuntimeThrowWhileRemovingTheOldFolderKeepsTheNewCopy() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        on("emptying", () -> {
            throw new UncheckedIOException(new IOException("injected read error"));
        });
        assertThatThrownBy(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("The script was moved from 'From/mover', but tidying up the old copy failed")
                .hasMessageContaining("injected read error");
        assertThat(target.resolve("To").resolve("mover.py")).as("the new copy kept").hasContent("result=1");
        assertThat(target.resolve("From").resolve("mover.py")).doesNotExist();
        assertThat(repo.loadScriptByPath("To/mover")).isNotNull();
    }

    /** GAS-639: the same at the last step of a move, after the old copy is removed. */
    @Test
    void aRuntimeThrowAfterAMoveSaysItMoved() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        repo.setSaveStepHookForTesting(step -> {
            if (step.equals("moved")) {
                repo.setSaveStepHookForTesting(null);
                throw new IllegalStateException("injected after the move");
            }
        });
        assertThatThrownBy(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("The script was moved from 'From/mover'").hasMessageContaining("injected after the move");
        assertThat(target.resolve("To").resolve("mover.py")).as("the new copy kept").hasContent("result=1");
        assertThat(target.resolve("From")).doesNotExist();
    }

    /** GAS-639: a runtime throw whose undo fails still tells the caller which file is left. */
    @Test
    void aRuntimeThrowWhoseUndoFailsSaysWhichFilesAreLeft() throws Exception {
        repo.saveScript("keep", "result='old'", "", "me", "", "1.0", "");
        repo.setSaveStepHookForTesting(step -> {
            if (step.equals("py")) {
                repo.setSaveStepHookForTesting(null);
                try {
                    Files.delete(target.resolve("keep.py"));
                    Files.createDirectories(target.resolve("keep.py").resolve("in-the-way"));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                throw new IllegalStateException("injected");
            }
        });
        assertThatThrownBy(() -> repo.saveScript("keep", "result='new'", "", "me", "", "2.0", ""))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("injected")
                .hasMessageContaining("putting back what it wrote failed too: keep.py in an unknown state (in " + target + ")")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    /** GAS-639: an entry a partial merge cannot move back keeps its name, so the message names both folders. */
    @Test
    void anEntryThatCannotBeMovedBackIsNamedWithItsFolders() throws Exception {
        repo.saveScript("report", "result='old'", "", "me", "alpha", "1.0", "");
        Files.writeString(Files.createDirectories(target.resolve("Alpha")).resolve("notes.txt"), "kept");
        String[] moved = new String[1];
        repo.setSaveStepHookForTesting(step -> {
            if (step.equals("merging")) {
                repo.setSaveStepHookForTesting(null);
                try {
                    moved[0] = entries(target.resolve("Alpha")).stream().filter(n -> n.startsWith("report")).findFirst().get();
                    Files.writeString(target.resolve("alpha").resolve(moved[0]), "someone else's");   // takes the old place
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                throw new ScriptConflictException("injected partway");
            }
        });
        Throwable refused = org.assertj.core.api.Assertions.catchThrowable(
                () -> repo.saveScript("report", "result='new'", "", "me", "Alpha", "2.0", "", "alpha/report"));
        assertThat(refused).isInstanceOf(ScriptConflictException.class).hasMessageEndingWith(
                "The case change was not all undone: Alpha/" + moved[0] + " was not moved back to alpha/" + moved[0] + ".");
    }

    /** r13 5, probe P5: the old copy's folder removed out of band: refused as that, not as a moved scripts folder. */
    @Test
    void aMoveWhoseOldFolderWasRemovedSaysSo() throws Exception {
        repo.saveScript("mover", "result=1", "", "me", "From", "1.0", "");
        on("checked", () -> deleteTree(target.resolve("From")));
        assertThatThrownBy(() -> repo.saveScript("mover", "result=1", "", "me", "To", "1.0", "", "From/mover"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Nothing was saved: the script to move, 'From/mover', is no longer there");
        assertThat(target.resolve("To").resolve("mover.py")).as("the new copy put back").doesNotExist();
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
        Files.createDirectories(next.resolve("Sub"));
        Files.writeString(next.resolve("Sub").resolve("s0.py"), "theirs");
        Files.writeString(next.resolve("Sub").resolve("s0.meta.json"), "{\"name\": \"s0\"}");
        at("meta", true);
        assertThatThrownBy(() -> repo.saveScript("s0", "result=1", "", "me", "Sub", "1.0", ""))
                .hasMessageContaining("Nothing was saved")
                .hasMessageContaining("(" + target + ") was moved or removed");   // r13 6: the root, not the save's folder
        assertThat(old.resolve("Sub").resolve("s0.py")).as("the folder moved away as it was").doesNotExist();
        assertThat(old.resolve("Sub").resolve("s0.meta.json")).doesNotExist();
        assertThat(target.resolve("Sub").resolve("s0.py")).as("the folder swapped in untouched").hasContent("theirs");
        assertThat(target.resolve("Sub").resolve("s0.meta.json")).hasContent("{\"name\": \"s0\"}");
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
            // r13 4: not "Nothing was saved": what it wrote is still there, and the message says where
            assertThatThrownBy(() -> repo.saveScript("s0", "result=1", "", "me", "", "1.0", ""))
                    .isInstanceOf(IOException.class).hasMessageNotContaining("Nothing was saved")
                    .hasMessageContaining("could not be put back").hasMessageContaining("[s0.py] left as written")
                    .hasMessageContaining("at " + target + " when it wrote them");
        } finally {
            System.setErr(err);
        }
        assertThat(target.resolve("s0.py")).as("the folder swapped in: its file not undone").hasContent("theirs");
        assertThat(target.resolve("s0.meta.json")).as("nor written into").doesNotExist();
        assertThat(old.resolve("s0.py")).as("left where it was written").hasContent("result=1");
        assertThat(captured.toString(StandardCharsets.UTF_8)).contains("A refused save left").contains("s0.py");
    }
}
