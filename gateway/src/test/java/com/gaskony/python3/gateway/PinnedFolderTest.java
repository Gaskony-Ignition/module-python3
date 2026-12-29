package com.gaskony.python3.gateway;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How one file is replaced: what the file system refuses, what goes wrong part-way, and what the new file keeps. */
class PinnedFolderTest {

    @TempDir Path tmp;

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static long entries(Path folder) throws IOException {
        try (var list = Files.list(folder)) {
            return list.count();
        }
    }

    /** A read-only folder refuses the temporary file, a mounted file refuses to be moved over: both are written in place. */
    @Test
    void aFileThatCannotBeReplacedIsWrittenInPlace() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            for (String step : new String[] {"temporary", "move"}) {
                Path folder = Files.createDirectory(tmp.resolve(step + withoutHandle));
                Path file = Files.writeString(folder.resolve("a.py"), "old");
                Path same = Files.createLink(tmp.resolve("same-" + step + withoutHandle), file);
                try (PinnedFolder pinned = new PinnedFolder(folder, withoutHandle, false)) {
                    pinned.replacingForTesting = at -> {
                        if (at.equals(step)) {
                            throw step.equals("temporary") ? new AccessDeniedException(at)
                                    : new FileSystemException(at, null, "Device or resource busy");
                        }
                    };
                    pinned.write("a.py", bytes("new"));
                }
                assertThat(file).hasContent("new");
                assertThat(same).as("the same file").hasContent("new");
                assertThat(entries(folder)).as("no temporary left").isEqualTo(1);
            }
        }
    }

    /** Anything else, a full disk for one, is not a reason to empty the file and try again. */
    @Test
    void aTemporaryThatCannotBeWrittenLeavesTheFileAlone() throws Exception {
        Path file = Files.writeString(tmp.resolve("a.py"), "old");
        try (PinnedFolder pinned = new PinnedFolder(tmp, false, false)) {
            pinned.replacingForTesting = at -> {
                throw new FileSystemException(at, null, "No space left on device");
            };
            assertThatThrownBy(() -> pinned.write("a.py", bytes("new"))).hasMessageContaining("No space left");
        }
        assertThat(file).hasContent("old");
    }

    /** The file made through a dangling link, with the write failing once it is there (a full disk), must not stay. */
    @Test
    void aFileMadeThroughALinkAndWrittenPartWayIsRemoved() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            Path folder = Files.createDirectory(tmp.resolve("p" + withoutHandle));
            Path target = tmp.resolve("half" + withoutHandle + ".py");
            Path link = Files.createSymbolicLink(folder.resolve("a.py"), target);
            try (PinnedFolder pinned = new PinnedFolder(folder, withoutHandle, false)) {
                pinned.replacingForTesting = at -> {
                    assertThat(target).as("made before the failure").exists();
                    throw new IOException("No space left on device");
                };
                assertThatThrownBy(() -> pinned.write("a.py", bytes("new"))).hasMessageContaining("No space left");
                assertThat(pinned.neverWritten()).containsExactly("a.py");
            }
            assertThat(target).doesNotExist();
            assertThat(Files.isSymbolicLink(link)).isTrue();
        }
    }

    @Test
    void undoingAFileMadeThroughALinkRemovesTheFileAndKeepsTheLink() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            Path folder = Files.createDirectory(tmp.resolve("f" + withoutHandle));
            Path target = tmp.resolve("made" + withoutHandle + ".py");
            Path link = Files.createSymbolicLink(folder.resolve("a.py"), target);
            try (PinnedFolder pinned = new PinnedFolder(folder, withoutHandle, false)) {
                pinned.write("a.py", bytes("new"));
                assertThat(target).hasContent("new");
                assertThat(pinned.restore()).isTrue();
            }
            assertThat(target).doesNotExist();
            assertThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS)).isTrue();
        }
    }

    @Test
    void theReplacementKeepsTheGroupAndPermissions() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            Configuration posix = Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix").build();
            try (FileSystem fs = Jimfs.newFileSystem(posix)) {
                Path folder = Files.createDirectories(fs.getPath("/scripts"));
                Path file = Files.writeString(folder.resolve("a.py"), "old");
                PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class);
                view.setGroup(fs.getUserPrincipalLookupService().lookupPrincipalByGroupName("colleagues"));
                view.setPermissions(java.nio.file.attribute.PosixFilePermissions.fromString("rw-rw----"));
                try (PinnedFolder pinned = new PinnedFolder(folder, withoutHandle, false)) {
                    pinned.write("a.py", bytes("new"));
                }
                PosixFileAttributes after = Files.readAttributes(file, PosixFileAttributes.class);
                assertThat(after.group().getName()).isEqualTo("colleagues");
                assertThat(java.nio.file.attribute.PosixFilePermissions.toString(after.permissions())).isEqualTo("rw-rw----");
                assertThat(file).hasContent("new");
            }
        }
    }
}
