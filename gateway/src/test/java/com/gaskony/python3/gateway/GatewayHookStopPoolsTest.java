package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Module stop: the pools, then their Jedi cache. The init thread is only waited for briefly, so it can finish a pool
 * afterwards. {@code hook.shutdown()} is not called: it ends the timeout executor the other tests share. Runs a real
 * python3.
 */
class GatewayHookStopPoolsTest {

    @TempDir Path dir;

    @AfterEach
    void reset() {
        Python3Executor.removeCacheRoot();
    }

    @Test
    void stoppingShutsThePoolsAndRemovesTheirCacheForGood() throws Exception {
        Path root = dir.resolve("jc");
        Python3Executor.setCacheRoot(root);
        Python3ProcessPool pool = new Python3ProcessPool("python3", 1);
        GatewayHook hook = new GatewayHook();
        assertThat(hook.publishPools(managerOf(pool))).isTrue();
        assertThat(root).isDirectory();

        hook.stopPools();

        assertThat(pool.isShutdown()).isTrue();
        assertThat(root).doesNotExist();
        Python3Executor late = new Python3Executor("python3");   // as a replacement already under way would
        try {
            assertThat(late.execute("result = 1", Collections.emptyMap()).isSuccess()).isTrue();
            assertThat(root).doesNotExist();
        } finally {
            late.shutdown();
        }
    }

    @Test
    void aPoolFinishedAfterTheStopIsShutDownAndNotUsed() throws Exception {
        GatewayHook hook = new GatewayHook();
        hook.stopPools();
        Python3ProcessPool pool = new Python3ProcessPool("python3", 1);
        try {
            assertThat(hook.publishPools(managerOf(pool))).isFalse();
            assertThat(pool.isShutdown()).isTrue();
        } finally {
            pool.shutdown();
        }
    }

    /** The start-up thread itself, finishing its pools after the stop. */
    @Test
    void aStopDuringStartUpIsNotLoggedAsAFailure() throws Exception {
        GatewayHook hook = new GatewayHook();
        java.lang.reflect.Field distributions = GatewayHook.class.getDeclaredField("distributionManager");
        distributions.setAccessible(true);
        distributions.set(hook, new PythonDistributionManager(dir.resolve("data"), false));
        System.setProperty("ignition.python3.versions", "3");
        System.setProperty("ignition.python3.path.3", "python3");
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            hook.stopPools();
            System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
            hook.runDeferredInit();
        } finally {
            System.setErr(err);
            System.clearProperty("ignition.python3.versions");
            System.clearProperty("ignition.python3.path.3");
        }
        assertThat(captured.toString(StandardCharsets.UTF_8)).contains("stopped before Python start-up finished")
                .doesNotContain("ERROR");
    }

    /** A start-up interrupted by the stop throws from wherever it was: that is the stop, not a failure. */
    @Test
    void aStartUpBrokenByTheStopIsNotLoggedAsAFailure() {
        GatewayHook hook = new GatewayHook();   // with nothing set up, so the start-up throws at its first step
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            hook.stopStartUp();
            System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
            hook.runDeferredInit();
        } finally {
            System.setErr(err);
        }
        assertThat(captured.toString(StandardCharsets.UTF_8)).contains("Module stopped during Python start-up")
                .doesNotContain("ERROR");
    }

    /** A pool that cannot start because the module is stopping is not that Python's fault. */
    @Test
    void aPoolBrokenByTheStopIsNotLoggedAsAFailure() throws Exception {
        GatewayHook hook = new GatewayHook();
        java.lang.reflect.Field distributions = GatewayHook.class.getDeclaredField("distributionManager");
        distributions.setAccessible(true);
        distributions.set(hook, new PythonDistributionManager(dir.resolve("data"), false));
        System.setProperty("ignition.python3.versions", "3");
        System.setProperty("ignition.python3.path.3", dir.resolve("no-python").toString());
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            hook.stopStartUp();
            System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
            hook.runDeferredInit();
        } finally {
            System.setErr(err);
            System.clearProperty("ignition.python3.versions");
            System.clearProperty("ignition.python3.path.3");
        }
        assertThat(captured.toString(StandardCharsets.UTF_8)).contains("Module stopped during Python start-up")
                .doesNotContain("Failed to initialize pool for Python");
    }

    private static PoolManager managerOf(Python3ProcessPool pool) {
        PoolManager manager = new PoolManager("3");
        manager.registerPool("3", pool, "python3");
        return manager;
    }
}
