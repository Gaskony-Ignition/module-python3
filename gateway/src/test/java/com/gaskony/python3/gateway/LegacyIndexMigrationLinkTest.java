package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The legacy {@code index.json} migration makes folders as a save does: never through a folder of the tree that is a link
 * (it wrote outside the tree), nor by making the root itself again; a refused script is kept aside and index.json archived,
 * so a later start does not migrate again. Review r11 finding 2, r12 finding 3.
 */
class LegacyIndexMigrationLinkTest {

    @TempDir Path dir;
    Python3ScriptRepository repo;

    @AfterEach
    void stop() {
        if (repo != null) {
            repo.close();
        }
    }

    @Test
    void aScriptInALinkedFolderIsNotMigratedOutOfTheTree() throws Exception {
        Path base = Files.createDirectories(dir.resolve("python3-integration"));
        Path scripts = Files.createDirectories(base.resolve("scripts"));
        Path elsewhere = Files.createDirectories(dir.resolve("elsewhere"));
        Files.createSymbolicLink(scripts.resolve("Inner"), elsewhere);
        Files.writeString(scripts.resolve("index.json"), "{"
            + "\"ok\": {\"id\": \"ok\", \"name\": \"ok\", \"code\": \"result=1\", \"folderPath\": \"\"},"
            + "\"x\": {\"id\": \"x\", \"name\": \"x\", \"code\": \"result=2\", \"folderPath\": \"Inner\"}}");

        repo = new Python3ScriptRepository(base);

        assertThat(repo.loadScriptByPath("ok")).as("the script in a real folder is migrated").isNotNull();
        assertThat(elsewhere.resolve("x.py")).as("nothing written through the linked folder").doesNotExist();
        assertThat(scripts.resolve("index.json")).as("archived, as when every script is migrated").doesNotExist();
        try (var l = Files.list(scripts)) {
            Path aside = l.filter(p -> p.getFileName().toString().startsWith("index.json.refused-")).findFirst().orElseThrow();
            assertThat(Files.readString(aside)).as("the refused entry kept aside").contains("\"x\"").doesNotContain("\"ok\"");
        }

        // r12 3: a second start does not migrate again, so a script deleted since stays deleted
        repo.deleteScript("ok");
        repo.close();
        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("ok")).as("the deleted script is not brought back").isNull();
        assertThat(elsewhere.resolve("x.py")).doesNotExist();
    }
}
