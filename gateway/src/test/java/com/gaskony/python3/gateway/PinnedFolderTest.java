package com.gaskony.python3.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A file written in place through the held folder: what is undone when the write fails part-way. */
class PinnedFolderTest {

    @TempDir Path tmp;

    @Test
    void aWriteThatFailsPartWayIsUndone() throws Exception {
        for (boolean withoutHandle : new boolean[] {false, true}) {
            for (boolean linked : new boolean[] {false, true}) {
                String name = "" + withoutHandle + linked;
                Path folder = Files.createDirectory(tmp.resolve("folder" + name));
                Path file = folder.resolve("a.py");
                Path content = linked ? tmp.resolve("real" + name + ".py") : file;
                Files.writeString(content, "old");
                if (linked) {
                    Files.createSymbolicLink(file, content);
                }
                try (PinnedFolder pinned = new PinnedFolder(folder, withoutHandle, false)) {
                    AtomicBoolean full = new AtomicBoolean(true);
                    pinned.writingForTesting = written -> {
                        if (full.getAndSet(false)) {
                            throw new IOException("File too large");
                        }
                    };
                    assertThatThrownBy(() -> pinned.write("a.py", "new".getBytes(StandardCharsets.UTF_8)))
                            .hasMessageContaining("File too large");
                    assertThat(content).as("the old content was gone by then").hasContent("");
                    assertThat(pinned.written()).containsExactly("a.py");
                    assertThat(pinned.neverWritten()).isEmpty();
                    assertThat(pinned.restore()).isTrue();
                    assertThat(pinned.undoneText()).isEqualTo("a.py was put back");
                }
                assertThat(content).hasContent("old");
                assertThat(Files.isSymbolicLink(file)).isEqualTo(linked);
            }
        }
    }
}
