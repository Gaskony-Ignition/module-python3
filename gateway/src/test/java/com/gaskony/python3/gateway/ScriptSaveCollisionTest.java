package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two saves at once, made to collide every time: the first is held between its check and its write while the second is
 * started, and is let go only once the second is either waiting for the repository's lock or has finished. With the lock
 * it waits, then sees what the first wrote and is refused; without it, it finishes inside the first one's window and both
 * succeed.
 */
class ScriptSaveCollisionTest {

    @TempDir Path dir;
    /** Runs on the first save to reach the repository's save, before it takes that method's lock itself. */
    private Runnable beforeSave;
    Python3ScriptRepository repo;

    private Thread second;
    private final AtomicReference<Throwable> secondFailed = new AtomicReference<>();

    @BeforeEach
    void open() throws Exception {
        repo = new Python3ScriptRepository(dir) {
            @Override
            public SavedScript saveScript(String name, String code, String description, String author, String folderPath,
                                          String version, String pythonVersion, String previousPath) throws IOException {
                Runnable first = beforeSave;
                if (first != null) {
                    beforeSave = null;
                    first.run();
                }
                return super.saveScript(name, code, description, author, folderPath, version, pythonVersion, previousPath);
            }
        };
    }

    @AfterEach
    void stop() {
        repo.setSaveStepHookForTesting(null);
        repo.close();
    }

    private interface Save {
        void run() throws Exception;
    }

    /**
     * Starts {@code save} on another thread, and returns once it has finished or waits for the repository's lock while this
     * thread, the first save's, holds it.
     */
    private void startSecond(Save save) {
        second = new Thread(() -> {
            try {
                save.run();
            } catch (Throwable t) {
                secondFailed.set(t);
            }
        });
        long first = Thread.currentThread().getId();
        second.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (second.getState() != Thread.State.TERMINATED && !waitsFor(second, first)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("the second call neither finished nor waited for the first one's lock");
            }
            Thread.onSpinWait();
        }
    }

    private boolean waitsFor(Thread t, long owner) {
        ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(t.getId());
        return info != null && info.getThreadState() == Thread.State.BLOCKED && info.getLockInfo() != null
                && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(repo) && info.getLockOwnerId() == owner;
    }

    private Throwable secondOutcome() throws InterruptedException {
        second.join();
        return secondFailed.get();
    }

    @Test
    void twoCallersCreatingTheSameScriptAtOnceGetOneWinnerAndOneRefusal() throws Exception {
        beforeSave = () -> startSecond(() -> repo.createScript("race", "result=2", "", "me", "R", "1.0", ""));

        repo.createScript("race", "result=1", "", "me", "R", "1.0", "");

        assertThat(secondOutcome()).isInstanceOf(ScriptConflictException.class).hasMessageContaining("already exists");
        assertThat(repo.loadScriptByPath("R/race").getCode()).as("the winner's code").isEqualTo("result=1");
    }

    @Test
    void twoEditorsSavingOverTheSameVersionAtOnceGetOneWinnerAndOneRefusal() throws Exception {
        repo.saveScript("shared", "result=0", "", "me", "F", "1.0", "");
        String opened = Python3ScriptRepository.hashOf(repo.loadScriptByPath("F/shared"));
        beforeSave = () -> startSecond(() -> repo.saveScriptIfUnchanged(opened, "shared", "result=2", "", "b", "F", "1.0", ""));

        repo.saveScriptIfUnchanged(opened, "shared", "result=1", "", "a", "F", "1.0", "");

        assertThat(secondOutcome()).isInstanceOf(ScriptConflictException.class).hasMessageContaining("changed by someone else");
        assertThat(repo.loadScriptByPath("F/shared").getCode()).as("the winner's code").isEqualTo("result=1");
    }

    /** A delete that empties its folder, and a save into that folder at the same moment. */
    @Test
    void aSaveIntoTheFolderADeleteIsEmptyingWaitsForTheDelete() throws Exception {
        repo.saveScript("gone", "result=1", "", "me", "F", "1.0", "");
        repo.setSaveStepHookForTesting(step -> {
            if (!step.equals("emptying")) {
                return;   // "emptying": the delete has removed the files and is about to remove the folder
            }
            repo.setSaveStepHookForTesting(null);
            startSecond(() -> repo.saveScript("kept", "result=2", "", "me", "F", "1.0", ""));
        });

        assertThat(repo.deleteScript("F/gone")).isTrue();

        assertThat(secondOutcome()).isNull();
        assertThat(repo.loadScriptByPath("F/kept")).isNotNull();
        assertThat(repo.loadScriptByPath("F/gone")).isNull();
    }

    @Test
    void twoSavesOfNamesDifferingOnlyByCaseAtOnceMakeOneScript() throws Exception {
        repo.setSaveStepHookForTesting(step -> {
            if (!step.equals("folders")) {
                return;   // "folders": the first save has made its checks and written nothing
            }
            repo.setSaveStepHookForTesting(null);
            startSecond(() -> repo.saveScript("Report", "result=2", "", "me", "F", "1.0", ""));
        });

        repo.saveScript("report", "result=1", "", "me", "F", "1.0", "");

        assertThat(secondOutcome()).isInstanceOf(ScriptConflictException.class).hasMessageContaining("'report' already exists");
        assertThat(repo.listScripts()).hasSize(1);
    }
}
