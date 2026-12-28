package com.gaskony.python3.gateway;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.Set;

/** File steps of the legacy {@code index.json} migration in {@link Python3ScriptRepository}. */
final class ScriptFiles {

    private ScriptFiles() {
    }

    /** The entry of {@code dir} named {@code name}, exactly if there is one, else in any case; null if none. */
    static Path namedIgnoringCase(Path dir, String name) throws IOException {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        if (Files.exists(dir.resolve(name), LinkOption.NOFOLLOW_LINKS)) {
            return dir.resolve(name);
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

    /**
     * {@code folder} ("A/b") spelt as its folders already are under {@code root}, segment by segment, in any case; a segment
     * not there yet keeps its own spelling. A folder is one folder whatever its case, as a save treats it: two legacy entries
     * in "F" and "f" made two folders on a case-sensitive file system, and a later save of one went into the hidden other.
     */
    static String spellingOnDisk(Path root, String folder) throws IOException {
        if (folder.isEmpty()) {
            return folder;
        }
        StringBuilder out = new StringBuilder();
        Path at = root;
        for (String seg : folder.split("/")) {
            Path found = namedIgnoringCase(at, seg);
            String use = found != null && Files.isDirectory(found, LinkOption.NOFOLLOW_LINKS)
                ? found.getFileName().toString() : seg;
            out.append(out.length() == 0 ? "" : "/").append(use);
            at = at.resolve(use);
        }
        return out.toString();
    }
}
