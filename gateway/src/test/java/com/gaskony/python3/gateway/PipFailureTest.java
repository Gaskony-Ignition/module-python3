package com.gaskony.python3.gateway;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PipFailureTest {
    @Test
    void anOperatingSystemPythonThatRefusesPipIsExplained() {
        String m = Python3PackageManager.explainPipFailure("error: externally-managed-environment\n× This environment is externally managed");
        assertThat(m).contains("PEP 668").contains("ignition.python3.venv");
        assertThat(Python3PackageManager.explainPipFailure("No matching distribution")).isEqualTo("No matching distribution");
    }
}
