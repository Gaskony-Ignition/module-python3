package com.gaskony.python3.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** What an upgrade from 4.x must survive. */
class UpgradeFrom4Test {

    @TempDir Path dir;

    @Test
    void aFourPointXMetaFileWithASignatureStillLoads() throws Exception {
        Path scripts = Files.createDirectories(dir.resolve("scripts/Old"));
        Files.writeString(scripts.resolve("legacy.py"), "result = 7\n");
        Files.writeString(scripts.resolve("legacy.meta.json"),
            "{\"name\":\"legacy\",\"description\":\"from 4.x\",\"author\":\"me\",\"createdDate\":\"2026-01-01T00:00:00Z\","
            + "\"version\":\"1.0\",\"signature\":\"abc123==\"}");
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        Python3ScriptRepository.SavedScript s = repo.loadScriptByPath("Old/legacy");
        assertThat(s).isNotNull();
        assertThat(s.getCode()).contains("result = 7");
        assertThat(s.getDescription()).isEqualTo("from 4.x");
        assertThat(s.getFolderPath()).isEqualTo("Old");
    }

    @Test
    void everyRemovedSettingStillPresentIsReported() {
        Map<String, String> env = Map.of("ignition.python3.admin.apikey", "x", "ignition.python3.enforce.signatures", "true");
        assertThat(RemovedSettings.findSet(env::get))
            .containsExactly("ignition.python3.admin.apikey", "ignition.python3.enforce.signatures");
        assertThat(RemovedSettings.findSet(k -> null)).isEmpty();
    }
}
