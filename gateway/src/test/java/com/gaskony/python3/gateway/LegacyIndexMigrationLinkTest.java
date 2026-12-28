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

    /** r14 2, probe M1: the archive move fails (its name taken): nothing is migrated, so a later start brings nothing back. */
    @Test
    void aFailedArchiveMoveWritesNothing() throws Exception {
        Path base = Files.createDirectories(dir.resolve("python3-integration"));
        Path scripts = Files.createDirectories(base.resolve("scripts"));
        Files.writeString(scripts.resolve("index.json"),
            "{\"ok\": {\"id\": \"ok\", \"name\": \"ok\", \"code\": \"result=1\", \"folderPath\": \"\"}}");

        repo = new Python3ScriptRepository(base, null, step -> {
            if (step.startsWith("archive ")) {
                try {
                    // the archive name is taken, so the move fails, as when another program holds index.json open
                    Files.writeString(scripts.resolve(step.substring("archive ".length())), "in the way");
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
        });
        assertThat(scripts.resolve("ok.py")).as("nothing migrated when the archive move fails").doesNotExist();
        assertThat(scripts.resolve("index.json")).as("left, to try again").exists();
        repo.close();

        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("ok")).as("migrated at the next start").isNotNull();
        assertThat(scripts.resolve("index.json")).doesNotExist();
        repo.deleteScript("ok");
        repo.close();

        repo = new Python3ScriptRepository(base);
        assertThat(repo.loadScriptByPath("ok")).as("a script deleted since is not brought back").isNull();
    }

    /** r15 1, probe Q2: an empty entry is refused and recorded, and neither stops the migration nor the repository's start. */
    @Test
    void anEmptyEntryIsRefusedAndTheRestMigrated() throws Exception {
        Path base = Files.createDirectories(dir.resolve("python3-integration"));
        Path scripts = Files.createDirectories(base.resolve("scripts"));
        Files.writeString(scripts.resolve("index.json"),
            "{\"a\": null, \"ok\": {\"id\": \"ok\", \"name\": \"ok\", \"code\": \"result=1\", \"folderPath\": \"\"}}");

        repo = new Python3ScriptRepository(base);

        assertThat(repo.loadScriptByPath("ok")).as("the entry after the empty one is migrated").isNotNull();
        try (var l = Files.list(scripts)) {
            Path aside = l.filter(p -> p.getFileName().toString().startsWith("index.json.refused-")).findFirst().orElseThrow();
            assertThat(Files.readString(aside)).as("the empty entry recorded").contains("\"a\": null");
        }
    }

    /** r15 2, probe Q4: an entry whose sidecar cannot be written is refused and leaves no .py behind to be listed. */
    @Test
    void anEntryWhoseSidecarFailsLeavesNothing() throws Exception {
        Path base = Files.createDirectories(dir.resolve("python3-integration"));
        Path scripts = Files.createDirectories(base.resolve("scripts"));
        Files.createDirectories(scripts.resolve("ok.meta.json").resolve("in-the-way"));   // the sidecar cannot be written
        Files.writeString(scripts.resolve("index.json"),
            "{\"ok\": {\"id\": \"ok\", \"name\": \"ok\", \"code\": \"result=1\", \"folderPath\": \"\"}}");

        repo = new Python3ScriptRepository(base);

        assertThat(scripts.resolve("ok.py")).as("the .py written for it removed").doesNotExist();
        assertThat(repo.loadScriptByPath("ok")).as("not listed").isNull();
        try (var l = Files.list(scripts)) {
            assertThat(l.anyMatch(p -> p.getFileName().toString().startsWith("index.json.refused-"))).as("recorded").isTrue();
        }
    }
}
