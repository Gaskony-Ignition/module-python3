package com.gaskony.python3.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * One folder a save writes into, held open: on Linux a {@link SecureDirectoryStream}, so every write and every undo goes to
 * that folder even if it is renamed meanwhile. Where the JDK has none (Windows, macOS) it goes by path, checking before each
 * write that the folder there is still the one first found, and it never undoes by path once it is not: it leaves the
 * files and says where. A folder is told by its file key, or where there is none (Windows) by its creation time. It keeps
 * each file's content from before the save, to put it back.
 */
final class PinnedFolder implements java.io.Closeable {
    // the repository's logger: these are its save's messages
    private static final Logger logger = LoggerFactory.getLogger(Python3ScriptRepository.class);

    private final Path dir;
    private final SecureDirectoryStream<Path> sds;
    private final boolean noFileKey;
    private final Object fileKey;
    private final Map<String, byte[]> before = new LinkedHashMap<>();
    /** What the save meant each file it opened for writing to hold; a file not here was never written. */
    private final Map<String, byte[]> wrote = new LinkedHashMap<>();
    /** Every name the save went to write, noted before the file is read: one that cannot be read is here too. */
    private final Set<String> attempted = new LinkedHashSet<>();
    private final List<String> left = new ArrayList<>();
    private boolean swapped;
    /** By path only: where each linked file written led, noted while the folder was still the one found. */
    private final Map<String, Path> linkedTo = new LinkedHashMap<>();

    /** Test seam: runs once a file is open and emptied, before its content is written; it throws as the file system would. */
    interface Writing {
        void emptied(String name) throws IOException;
    }

    Writing writingForTesting = name -> { };

    PinnedFolder(Path dir, boolean withoutHandle, boolean noFileKey) throws IOException {
        this.dir = dir;
        this.noFileKey = noFileKey;
        DirectoryStream<Path> ds = Files.newDirectoryStream(dir);
        if (ds instanceof SecureDirectoryStream && !withoutHandle) {
            sds = (SecureDirectoryStream<Path>) ds;
            try {
                fileKey = keyOf(sds.getFileAttributeView(BasicFileAttributeView.class).readAttributes());
            } catch (IOException | RuntimeException e) {
                ds.close();   // the handle is not leaked when its attributes cannot be read
                throw e;
            }
        } else {
            ds.close();
            sds = null;
            fileKey = keyOf(Files.readAttributes(dir, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS));
        }
    }

    /** What tells this folder from another at the same path: its file key, or on Windows (none) its creation time. */
    private Object keyOf(BasicFileAttributes a) {
        Object k = noFileKey ? null : a.fileKey();
        return k != null ? k : a.creationTime();
    }

    /** The files the save opened for writing. */
    List<String> written() {
        return new ArrayList<>(wrote.keySet());
    }

    /** The files the save went to write and could not read or open. */
    List<String> neverWritten() {
        List<String> names = new ArrayList<>(attempted);
        names.removeAll(wrote.keySet());
        return names;
    }

    /** What an undo that worked did with each file written: a new one removed, an existing one put back. */
    String undoneText() {
        return wrote.keySet().stream()
                .map(name -> name + (before.get(name) == null ? " was removed again" : " was put back"))
                .collect(Collectors.joining(", "));
    }

    /** What a file the undo could not put back holds now, as far as reading it tells. */
    private String stateOf(String name) {
        try {
            byte[] now = read(name);
            if (now != null && java.util.Arrays.equals(now, wrote.get(name))) {
                return "left as written";
            }
            if (now != null && java.util.Arrays.equals(now, before.get(name))) {
                return "as it was before";
            }
        } catch (IOException e) {
            logger.debug("Reading {} in {} after a failed undo: {}", name, dir, e.toString());
        }
        return "in an unknown state";
    }

    /** By path only: refuses to touch the folder at the path once it is not the one first found. */
    private void requireStillHere() throws IOException {
        if (sds == null && fileKey != null && !isAt(dir)) {
            throw new NoSuchFileException(dir.toString(), null, "the folder at this path is not the one the save found");
        }
    }

    void delete(String name) throws IOException {
        requireStillHere();
        try {
            if (sds != null) {
                sds.deleteFile(rel(name));
            } else {
                Files.delete(dir.resolve(name));
            }
        } catch (NoSuchFileException e) {
            // already gone
        }
    }

    private Path rel(String name) {
        return dir.getFileSystem().getPath(name);
    }

    private java.nio.channels.SeekableByteChannel open(String name, Set<? extends java.nio.file.OpenOption> options)
            throws IOException {
        return sds != null ? sds.newByteChannel(rel(name), options) : Files.newByteChannel(dir.resolve(name), options);
    }

    private byte[] read(String name) throws IOException {
        try (var ch = open(name, Set.of(StandardOpenOption.READ))) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(8192);
            while (ch.read(buf) > 0) {
                out.write(buf.array(), 0, buf.position());
                buf.clear();
            }
            return out.toByteArray();
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    void write(String name, byte[] data) throws IOException {
        requireStillHere();
        attempted.add(name);
        if (!before.containsKey(name)) {
            before.put(name, read(name));
        }
        // opening it would make the missing target, which the undo (it removes the link) would leave behind
        if (before.get(name) == null && isLink(name)) {
            throw new IOException(name + " is a link to a missing file: repair or remove it");
        }
        if (sds == null && Files.isSymbolicLink(dir.resolve(name))) {
            linkedTo.put(name, dir.resolve(Files.readSymbolicLink(dir.resolve(name))));
        }
        try (var ch = open(name, Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE))) {
            wrote.putIfAbsent(name, data);   // noted before the old content goes: a failure from here on is undone
            ch.truncate(0);
            writingForTesting.emptied(name);
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(data);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
        }
    }

    private boolean isLink(String name) throws IOException {
        try {
            return (sds != null
                    ? sds.getFileAttributeView(rel(name), BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).readAttributes()
                    : Files.readAttributes(dir.resolve(name), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS))
                    .isSymbolicLink();
        } catch (NoSuchFileException e) {
            return false;
        }
    }

    /** Whether this is still the folder at {@code expected}: the same key (with none at all, only that a folder is there). */
    boolean isAt(Path expected) {
        try {
            BasicFileAttributes a = Files.readAttributes(expected, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return a.isDirectory() && (fileKey == null || fileKey.equals(keyOf(a)));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Puts every file written back as it was: removed if it was not there, its old content if it was. False when it was
     * not undone: by path, once the folder at the path is another one, the undo would change that folder's files.
     */
    boolean restore() {
        if (sds == null && fileKey != null && !isAt(dir)) {
            if (!wrote.isEmpty()) {
                logger.warn("A refused save left {} as written in the folder that was at {} when it wrote them; that folder"
                    + " is no longer there, so they were not undone", wrote.keySet(), dir);
                swapped = true;
                for (String name : wrote.keySet()) {
                    // what was written through a link is at its target, wherever the folder has gone
                    left.add(linkedTo.containsKey(name) ? name + " (a link to " + linkedTo.get(name) + ")" : name);
                }
                return false;
            }
            return true;
        }
        List<String> names = written();   // a file never opened for writing needs no undo
        java.util.Collections.reverse(names);
        for (String name : names) {
            byte[] was = before.get(name);
            try {
                if (was == null) {
                    try {
                        if (sds != null) {
                            sds.deleteFile(rel(name));
                        } else {
                            Files.deleteIfExists(dir.resolve(name));
                        }
                    } catch (NoSuchFileException e) {
                        // already gone: that is what a delete is for
                    }
                } else {
                    write(name, was);   // a write-back that finds nothing (its folder gone) is not an undo
                }
            } catch (IOException e) {
                logger.warn("Could not undo the refused save's {} in {}: {}", name, dir, e.toString());
                left.add(name + " " + stateOf(name));
            }
        }
        return left.isEmpty();
    }

    /** Whether the undo was skipped because the folder at the path is no longer the one written. */
    boolean swapped() {
        return swapped;
    }

    /** The files restore() did not put back: by name for a swapped folder, else each with its state. */
    List<String> left() {
        return new ArrayList<>(left);
    }

    @Override
    public void close() {
        if (sds != null) {
            try {
                sds.close();
            } catch (IOException e) {
                logger.debug("Closing {}: {}", dir, e.getMessage());
            }
        }
    }
}
