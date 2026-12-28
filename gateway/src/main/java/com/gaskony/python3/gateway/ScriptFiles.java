package com.gaskony.python3.gateway;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.Set;

/** File steps of the legacy {@code index.json} migration in {@link Python3ScriptRepository}. */
final class ScriptFiles {

    private ScriptFiles() {
    }

    /** The entry of {@code dir} named {@code name} in any case, or null (a missing folder has none). */
    static Path namedIgnoringCase(Path dir, String name) throws IOException {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (var l = Files.list(dir)) {
            return l.filter(p -> p.getFileName().toString().equalsIgnoreCase(name)).findFirst().orElse(null);
        }
    }

    /** Writes {@code text} as UTF-8; {@code opened} runs once the file is open (truncated, if asked) and before the write. */
    static void write(Path file, String text, Runnable opened, OpenOption... options) throws IOException {
        try (var ch = Files.newByteChannel(file, Set.of(options))) {
            opened.run();
            ByteBuffer buf = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
        }
    }
}
