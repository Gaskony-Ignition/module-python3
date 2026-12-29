package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

    private static PoolManager managerOf(Python3ProcessPool pool) {
        PoolManager manager = new PoolManager("3");
        manager.registerPool("3", pool, "python3");
        return manager;
    }
}
