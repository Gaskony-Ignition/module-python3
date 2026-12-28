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

    private Path scriptsWith(String indexJson) throws java.io.IOException {
        Path base = Files.createDirectories(dir.resolve("python3-integration"));
        Path scripts = Files.createDirectories(base.resolve("scripts"));
        Files.writeString(scripts.resolve("index.json"), indexJson);
        return scripts;
    }

    private static String refusedIn(Path scripts) throws java.io.IOException {
        try (var l = Files.list(scripts)) {
            Path aside = l.filter(p -> p.getFileName().toString().startsWith("index.json.refused-")).findFirst().orElseThrow();
            return Files.readString(aside);
        }
    }

    private static final String OK = "\"ok\": {\"id\": \"ok\", \"name\": \"ok\", \"code\": \"result=1\", \"folderPath\": \"\"}";

    /** r16 1, probe P1: the .py write fails after the file is made (a full disk): the part-written .py is removed. */
    @Test
    void aPyWriteThatFailsPartWayLeavesNoPy() throws Exception {
        Path scripts = scriptsWith("{" + OK + "}");
        repo = new Python3ScriptRepository(scripts.getParent(), null, step -> {
            if (step.equals("migrate ok.py")) {
                throw new java.io.UncheckedIOException(new java.io.IOException("No space left on device"));
            }
        });
        assertThat(scripts.resolve("ok.py")).as("no part-written .py left").doesNotExist();
        assertThat(repo.loadScriptByPath("ok")).isNull();
        assertThat(refusedIn(scripts)).contains("\"ok\"");
    }

    /** r16 1: the refused entries' file fails after it is made: no empty file is left where the log would point. */
    @Test
    void aRefusedFileThatFailsIsNotLeftEmpty() throws Exception {
        Path scripts = scriptsWith("{\"a\": null, " + OK + "}");
        repo = new Python3ScriptRepository(scripts.getParent(), null, step -> {
            if (step.startsWith("refused ")) {
                throw new java.io.UncheckedIOException(new java.io.IOException("No space left on device"));
            }
        });
        assertThat(repo.loadScriptByPath("ok")).isNotNull();
        try (var l = Files.list(scripts)) {
            assertThat(l.map(p -> p.getFileName().toString())).noneMatch(n -> n.startsWith("index.json.refused-"));
        }
    }

    /** r16 2: an entry of the wrong JSON type is refused on its own; the rest is migrated and the index archived. */
    @Test
    void anEntryOfTheWrongTypeIsRefusedOnItsOwn() throws Exception {
        Path scripts = scriptsWith("{\"a\": 5, \"b\": {\"name\": []}, " + OK + "}");
        repo = new Python3ScriptRepository(scripts.getParent());
        assertThat(repo.loadScriptByPath("ok")).as("migrated despite the others").isNotNull();
        assertThat(scripts.resolve("index.json")).as("archived").doesNotExist();
        assertThat(refusedIn(scripts)).contains("\"a\": 5").contains("\"b\"");
    }

    /**
     * r16 3, probe P6: a start killed between a .py and its sidecar, then the recovery: the cut-short .py is finished, with its
     * metadata, and a .py that is someone's own is left alone.
     */
    @Test
    void aCutShortPyIsFinishedAndAnotherFileLeftAlone() throws Exception {
        Path scripts = scriptsWith("{"
            + "\"a\": {\"name\": \"a\", \"code\": \"result=1\", \"author\": \"Ann\", \"folderPath\": \"\"},"
            + "\"b\": {\"name\": \"b\", \"code\": \"result=2\", \"author\": \"Bo\", \"folderPath\": \"\"},"
            + "\"c\": {\"name\": \"c\", \"code\": \"result=3\", \"author\": \"Cy\", \"folderPath\": \"\"}}");
        Files.writeString(scripts.resolve("a.py"), "result=1");   // written, then killed before the sidecar
        Files.writeString(scripts.resolve("b.py"), "resu");       // killed part-way through the .py
        Files.writeString(scripts.resolve("c.py"), "mine");       // someone's own file, not this migration's

        repo = new Python3ScriptRepository(scripts.getParent());

        assertThat(repo.loadScriptByPath("a").getAuthor()).as("its metadata written").isEqualTo("Ann");
        assertThat(scripts.resolve("b.py")).as("finished").hasContent("result=2");
        assertThat(repo.loadScriptByPath("b").getAuthor()).isEqualTo("Bo");
        assertThat(scripts.resolve("c.py")).as("left alone").hasContent("mine");
        assertThat(scripts.resolve("c.meta.json")).doesNotExist();
    }

    /** r16 4, probe P7: a second entry with the same name and folder as one migrated in this run, in any case, is refused. */
    @Test
    void aSecondEntryWithTheSameNameIsRefusedAndRecorded() throws Exception {
        Path scripts = scriptsWith("{"
            + "\"id1\": {\"name\": \"dup\", \"code\": \"result=1\", \"folderPath\": \"\"},"
            + "\"id2\": {\"name\": \"dup\", \"code\": \"result=2\", \"folderPath\": \"\"},"
            + "\"id3\": {\"name\": \"Dup\", \"code\": \"result=3\", \"folderPath\": \"\"}}");
        repo = new Python3ScriptRepository(scripts.getParent());
        assertThat(scripts.resolve("dup.py")).hasContent("result=1");
        assertThat(scripts.resolve("Dup.py")).as("not written beside it, to be hidden").doesNotExist();
        assertThat(refusedIn(scripts)).contains("\"id2\"").contains("\"id3\"");
    }

    /** r17 1, probe Q2: the recovery re-run skips dup (already there) and still refuses Dup, rather than writing it beside. */
    @Test
    void theRecoveryReRunStillRefusesACaseCollision() throws Exception {
        Path scripts = scriptsWith("{"
            + "\"id1\": {\"name\": \"dup\", \"code\": \"result=1\", \"folderPath\": \"\"},"
            + "\"id2\": {\"name\": \"Dup\", \"code\": \"result=2\", \"folderPath\": \"\"},"
            + "\"id3\": {\"name\": \"dup\", \"code\": \"result=3\", \"folderPath\": \"\"}}");
        repo = new Python3ScriptRepository(scripts.getParent());
        repo.close();
        Path archive;
        try (var l = Files.list(scripts)) {
            archive = l.filter(p -> p.getFileName().toString().startsWith("index.json.migrated-")).findFirst().orElseThrow();
        }
        try (var l = Files.list(scripts)) {
            for (Path p : l.filter(p -> p.getFileName().toString().startsWith("index.json.refused-")).toList()) {
                Files.delete(p);   // the first start's list, so only the re-run's is read below
            }
        }
        Files.move(archive, scripts.resolve("index.json"));   // the recovery in KNOWN_ISSUES

        repo = new Python3ScriptRepository(scripts.getParent());

        assertThat(scripts.resolve("Dup.py")).as("not written beside dup.py").doesNotExist();
        assertThat(scripts.resolve("dup.py")).hasContent("result=1");
        // id3 lands on dup.py itself, which the re-run skips: only the key recorded for id1 refuses it
        assertThat(refusedIn(scripts)).as("refused and recorded again").contains("\"id2\"").contains("\"id3\"");
    }

    /** r17 1: a .py already in the folder in another case (not an entry's) refuses the entry, as a save would. */
    @Test
    void aPyAlreadyThereInAnotherCaseRefusesTheEntry() throws Exception {
        Path scripts = scriptsWith("{\"id2\": {\"name\": \"Dup\", \"code\": \"result=2\", \"folderPath\": \"\"}}");
        Files.writeString(scripts.resolve("dup.py"), "mine");
        java.io.PrintStream err = System.err;
        java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
        System.setErr(new java.io.PrintStream(captured, true, java.nio.charset.StandardCharsets.UTF_8));
        try {
            repo = new Python3ScriptRepository(scripts.getParent());
        } finally {
            System.setErr(err);
        }
        // r18 2: refused for that reason, not for another failure that happens to refuse it too
        assertThat(captured.toString(java.nio.charset.StandardCharsets.UTF_8))
                .contains("Not migrating entry 'id2'").contains("'dup.py' is already in that folder");
        assertThat(scripts.resolve("Dup.py")).as("not written beside it").doesNotExist();
        assertThat(scripts.resolve("dup.py")).hasContent("mine");
        assertThat(refusedIn(scripts)).contains("\"id2\"");
    }

    /** r17 2: finishing a cut-short .py whose write fails leaves it as it was; a whole one only gets its sidecar. */
    @Test
    void finishingACutShortPyNeverTruncatesIt() throws Exception {
        Path scripts = scriptsWith("{"
            + "\"a\": {\"name\": \"a\", \"code\": \"result=1\", \"author\": \"Ann\", \"folderPath\": \"\"},"
            + "\"b\": {\"name\": \"b\", \"code\": \"result=2\", \"author\": \"Bo\", \"folderPath\": \"\"}}");
        Files.writeString(scripts.resolve("a.py"), "result=1");   // whole, killed before its sidecar
        Files.writeString(scripts.resolve("b.py"), "resu");       // cut short
        repo = new Python3ScriptRepository(scripts.getParent(), null, step -> {
            if (step.startsWith("writing ")) {
                throw new java.io.UncheckedIOException(new java.io.IOException("No space left on device"));
            }
        });
        assertThat(scripts.resolve("a.py")).as("a whole .py is not rewritten").hasContent("result=1");
        assertThat(repo.loadScriptByPath("a").getAuthor()).as("only its sidecar written").isEqualTo("Ann");
        assertThat(scripts.resolve("b.py")).as("a failed finish leaves it as it was").hasContent("resu");
        try (var l = Files.list(scripts)) {
            assertThat(l.map(p -> p.getFileName().toString())).as("no temporary file left").noneMatch(n -> n.contains(".migrating-"));
        }
    }

    /**
     * r18 1: legacy entries in "F" and "f", and one in "g" with "G" already there: each goes into the folder already spelt
     * that way, so no second folder is made and a later save of F/x is not lost in a hidden copy.
     */
    @Test
    void aFolderIsOneFolderWhateverItsCase() throws Exception {
        Path scripts = scriptsWith("{"
            + "\"a\": {\"name\": \"x\", \"code\": \"result=1\", \"folderPath\": \"F\"},"
            + "\"b\": {\"name\": \"y\", \"code\": \"result=2\", \"folderPath\": \"f\"},"
            + "\"c\": {\"name\": \"z\", \"code\": \"result=3\", \"folderPath\": \"g/Deep\"}}");
        Files.createDirectories(scripts.resolve("G"));
        Files.writeString(scripts.resolve("G").resolve("old.py"), "result=0");

        repo = new Python3ScriptRepository(scripts.getParent());

        assertThat(scripts.resolve("F").resolve("y.py")).as("in the folder made earlier in the run").exists();
        assertThat(scripts.resolve("G").resolve("Deep").resolve("z.py")).as("in the folder already on disk").exists();
        try (var l = Files.list(scripts)) {
            assertThat(l.map(p -> p.getFileName().toString())).as("no second folder").doesNotContain("f", "g");
        }
        repo.saveScript("x", "result='edited'", "", "me", "F", "2.0", "");
        assertThat(repo.loadScriptByPath("F/x").getCode()).as("the save is the listed copy").isEqualTo("result='edited'");
        assertThat(repo.loadScriptByPath("F/y")).isNotNull();
    }
}
