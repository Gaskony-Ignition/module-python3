package com.gaskony.python3.gateway;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The migration's case checks on a case-insensitive file system (Jimfs with Windows rules, as NTFS; APFS behaves the same),
 * where {@code Files.exists} finds "dup.py" for "Dup.py" and the name asked for is not the one on disk. Review r19 finding 1.
 */
class MigrationCaseInsensitiveTest {

    FileSystem fs;
    Path scripts;
    Python3ScriptRepository repo;

    @BeforeEach
    void open() throws Exception {
        fs = Jimfs.newFileSystem(Configuration.windows());
        scripts = Files.createDirectories(fs.getPath("C:\\data\\python3-integration\\scripts"));
    }

    @AfterEach
    void close() throws Exception {
        if (repo != null) {
            repo.close();
        }
        fs.close();
    }

    @Test
    void aNameInAnotherCaseIsFoundAsTheListingSpellsIt() throws Exception {
        Files.writeString(scripts.resolve("dup.py"), "mine");
        assertThat(ScriptFiles.namedIgnoringCase(scripts, "Dup.py").getFileName().toString()).isEqualTo("dup.py");
        assertThat(ScriptFiles.namedIgnoringCase(scripts, "dup.py").getFileName().toString()).isEqualTo("dup.py");
        assertThat(ScriptFiles.namedIgnoringCase(scripts, "other.py")).isNull();
    }

    @Test
    void aFolderIsSpeltAsTheListingSpellsIt() throws Exception {
        Files.createDirectories(scripts.resolve("G").resolve("Deep"));
        assertThat(ScriptFiles.spellingOnDisk(scripts, "g/deep")).isEqualTo("G/Deep");
        assertThat(ScriptFiles.spellingOnDisk(scripts, "g/New")).isEqualTo("G/New");
    }

    /** The r17 other-case refusal fires here too: an entry Dup beside a dup.py is refused and recorded, not skipped. */
    @Test
    void anEntryBesideAPyInAnotherCaseIsRefusedAndRecorded() throws Exception {
        Files.writeString(scripts.resolve("dup.py"), "mine");
        Files.writeString(scripts.resolve("index.json"),
            "{\"id2\": {\"name\": \"Dup\", \"code\": \"result=2\", \"folderPath\": \"\"}}");
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            repo = new Python3ScriptRepository(scripts.getParent());
        } finally {
            System.setErr(err);
        }
        assertThat(captured.toString(StandardCharsets.UTF_8))
                .contains("Not migrating entry 'id2'").contains("'dup.py' is already in that folder");
        assertThat(scripts.resolve("dup.py")).hasContent("mine");
        try (var l = Files.list(scripts)) {
            Path aside = l.filter(p -> p.getFileName().toString().startsWith("index.json.refused-")).findFirst().orElseThrow();
            assertThat(Files.readString(aside)).contains("\"id2\"");
        }
    }

    /**
     * r20 1: a file "GH" listed before a folder "gh" (Jimfs with Unix rules is case-sensitive and lists by name, so "GH"
     * comes first): the folder's spelling is used for "Gh", not the segment's own, so one folder is not split into two.
     */
    @Test
    void theFolderIsChosenOverAFileListedBeforeIt() throws Exception {
        try (FileSystem unix = Jimfs.newFileSystem(Configuration.unix())) {
            Path root = Files.createDirectories(unix.getPath("/scripts"));
            Files.writeString(root.resolve("GH"), "a file");
            Files.createDirectory(root.resolve("gh"));
            try (var l = Files.list(root)) {
                assertThat(l.map(p -> p.getFileName().toString()).toList()).as("the file is listed first").startsWith("GH");
            }
            assertThat(ScriptFiles.spellingOnDisk(root, "Gh/Deep")).isEqualTo("gh/Deep");
        }
    }

    /**
     * r21 L: a link "LK" (to a folder elsewhere) and a real folder "lk": "Lk" is spelt as the real folder, not the link, which
     * Jimfs with Unix rules lists first by name.
     */
    @Test
    void aRealFolderIsChosenOverALinkDifferingOnlyByCase() throws Exception {
        try (FileSystem unix = Jimfs.newFileSystem(Configuration.unix())) {
            Path root = Files.createDirectories(unix.getPath("/scripts"));
            Path elsewhere = Files.createDirectories(unix.getPath("/elsewhere"));
            Files.createSymbolicLink(root.resolve("LK"), elsewhere);
            Files.createDirectory(root.resolve("lk"));
            try (var l = Files.list(root)) {
                assertThat(l.map(p -> p.getFileName().toString()).toList()).as("the link is listed first").startsWith("LK");
            }
            assertThat(ScriptFiles.spellingOnDisk(root, "Lk/Deep")).isEqualTo("lk/Deep");
        }
    }

    /** r21 X: two real folders "AB" and "ab": "ab" keeps its exact spelling, though "AB" is listed first. */
    @Test
    void theExactSpellingIsChosenFirst() throws Exception {
        try (FileSystem unix = Jimfs.newFileSystem(Configuration.unix())) {
            Path root = Files.createDirectories(unix.getPath("/scripts"));
            Files.createDirectory(root.resolve("AB"));
            Files.createDirectory(root.resolve("ab"));
            try (var l = Files.list(root)) {
                assertThat(l.map(p -> p.getFileName().toString()).toList()).as("the other spelling is listed first").startsWith("AB");
            }
            assertThat(ScriptFiles.spellingOnDisk(root, "ab/Deep")).isEqualTo("ab/Deep");
        }
    }
}
