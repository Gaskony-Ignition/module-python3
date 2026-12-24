package com.gaskony.python3.gateway;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * PoolManager.getPool: a registered version gets its own pool, and a version with no pool is an
 * error, never a silent fallback to the default version's pool.
 */
class PoolManagerTest {

    @Test
    void aRegisteredVersionGetsItsOwnPoolAndNullOrEmptyGetsTheDefault() throws Exception {
        PoolManager manager = new PoolManager("3.11");
        Python3ProcessPool p311 = mock(Python3ProcessPool.class);
        Python3ProcessPool p312 = mock(Python3ProcessPool.class);
        manager.registerPool("3.11", p311, null);
        manager.registerPool("3.12", p312, null);

        assertThat(manager.getPool("3.12")).isSameAs(p312);
        assertThat(manager.getPool(null)).isSameAs(p311);
        assertThat(manager.getPool("")).isSameAs(p311);
    }

    @Test
    void aVersionWithNoPoolThrowsInsteadOfFallingBackToTheDefault() {
        PoolManager manager = new PoolManager("3.11");
        manager.registerPool("3.11", mock(Python3ProcessPool.class), null);

        assertThatThrownBy(() -> manager.getPool("3.13"))
            .isInstanceOf(PoolManager.VersionNotAvailableException.class)
            .hasMessageContaining("'3.13'")
            .hasMessageContaining("[3.11]");
    }

    @Test
    void theDefaultVersionWithNoPoolThrows() {
        PoolManager manager = new PoolManager("3.11");

        assertThatThrownBy(() -> manager.getPool(null))
            .isInstanceOf(PoolManager.VersionNotAvailableException.class)
            .hasMessageContaining("'3.11'");
    }
}
