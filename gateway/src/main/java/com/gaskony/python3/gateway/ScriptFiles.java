package com.gaskony.python3.gateway;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** File steps of the legacy {@code index.json} migration in {@link Python3ScriptRepository}. */
final class ScriptFiles {

    private ScriptFiles() {
    }

    /**
     * The entry of {@code dir} named {@code name} in any case, as the listing spells it (an exact match first), or null if none.
     * From the listing, not from {@code Files.exists}: on a case-insensitive file system (NTFS, APFS) that finds "dup.py" for
     * "Dup.py" and answers with the name asked for, not the one on disk.
     */
    static Path namedIgnoringCase(Path dir, String name) throws IOException {
        return namedIgnoringCase(dir, name, p -> true);
    }

    /** As above, among the entries that are {@code kind} only (a folder, say: a file of that name in another case is not). */
    static Path namedIgnoringCase(Path dir, String name, Predicate<Path> kind) throws IOException {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (var l = Files.list(dir)) {
            List<Path> same = l.filter(p -> p.getFileName().toString().equalsIgnoreCase(name)).filter(kind).toList();
            return same.stream().filter(p -> p.getFileName().toString().equals(name)).findFirst()
                .orElse(same.isEmpty() ? null : same.get(0));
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
     * {@code folder} ("A/b") spelt as its folders already are under {@code root}, segment by segment, in any case, as the
     * listing spells them (on any file system): of the entries there that differ only by case, the folder (not a link), the
     * exact spelling first; a file of that name is not a folder, wherever the listing puts it. A segment with no such folder
     * keeps its own spelling. A folder is one folder whatever
     * its case, as a save treats it: two legacy entries in "F" and "f" made two folders on a case-sensitive file system, and a
     * later save of one went into the hidden other.
     */
    static String spellingOnDisk(Path root, String folder) throws IOException {
        if (folder.isEmpty()) {
            return folder;
        }
        StringBuilder out = new StringBuilder();
        Path at = root;
        for (String seg : folder.split("/")) {
            Path found = namedIgnoringCase(at, seg, p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS));
            String use = found != null ? found.getFileName().toString() : seg;
            out.append(out.length() == 0 ? "" : "/").append(use);
            at = at.resolve(use);
        }
        return out.toString();
    }
}
