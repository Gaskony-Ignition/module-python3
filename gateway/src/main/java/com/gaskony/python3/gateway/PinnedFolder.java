package com.gaskony.python3.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    /** What the test seam is told before a step of replacing a file; it throws as the file system would. */
    interface ReplaceStep {
        void at(String step) throws IOException;
    }

    ReplaceStep replacingForTesting = step -> { };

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
        swapIn(name, data);
        wrote.putIfAbsent(name, data);   // from here the file holds what this save wrote
    }

    /**
     * Gives {@code name} its new content whole: written beside it, then moved over it in one step, so a JVM killed part-way
     * leaves the old content. What could not be written in place (read-only, immutable, not a file) is still refused. Where
     * the file can be written but not replaced (a read-only folder, a file that is a mount of its own, a group that cannot
     * be given to the new file) it is written in place.
     */
    private void swapIn(String name, byte[] data) throws IOException {
        BasicFileAttributes there = attributes(name);
        if (there != null && there.isSymbolicLink()) {
            if (leadsSomewhere(name)) {
                swapThroughLink(name, data);
            } else {
                writeThroughDanglingLink(name, data);
            }
            return;
        }
        if (there != null) {
            open(name, Set.of(StandardOpenOption.WRITE)).close();
        }
        String temporary = "." + Long.toUnsignedString(System.nanoTime()) + ".saving";
        boolean written = false;
        boolean moved = false;
        try {
            replacingForTesting.at("temporary");
            writeTo(temporary, data, Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW));
            written = true;   // there is room for the content: what fails from here is a refusal
            if (there != null) {
                keepGroupAndPermissions(name, temporary);
            }
            requireStillHere();
            replacingForTesting.at("move");
            if (sds != null) {
                sds.move(rel(temporary), sds, rel(name));
            } else {
                Files.move(dir.resolve(temporary), dir.resolve(name), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } catch (FileSystemException e) {
            if (there == null || !(written || e instanceof AccessDeniedException)) {
                throw e;
            }
            requireStillHere();
            logger.debug("{} in {} cannot be replaced ({}): writing it in place", name, dir, e.toString());
            writeTo(name, data, Set.of(StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING));
        } finally {
            if (!moved) {
                try {
                    remove(temporary);
                } catch (IOException e) {
                    logger.debug("Removing {} in {}: {}", temporary, dir, e.toString());
                }
            }
        }
    }

    /** Replaces what the link {@code name} leads to; the link stays. */
    private void swapThroughLink(String name, byte[] data) throws IOException {
        Path real = dir.resolve(name).toRealPath();   // by path, so checked against where the held folder's link leads
        try (PinnedFolder beside = new PinnedFolder(real.getParent(), sds == null, noFileKey)) {
            beside.replacingForTesting = replacingForTesting;
            String target = real.getFileName().toString();
            requireSameTarget(name, beside.attributes(target));
            beside.swapIn(target, data);
        }
    }

    /** Refuses a file that is not the one this folder's link leads to: the folder at the path may be another one by now. */
    private void requireSameTarget(String name, BasicFileAttributes found) throws IOException {
        requireStillHere();
        if (found == null || !Objects.equals(followed(name).fileKey(), found.fileKey())) {
            throw new NoSuchFileException(dir.resolve(name).toString(), null,
                    "the link at this path is not the one the save found");
        }
    }

    /** What the link {@code name} leads to, through this folder. */
    private BasicFileAttributes followed(String name) throws IOException {
        return sds != null ? sds.getFileAttributeView(rel(name), BasicFileAttributeView.class).readAttributes()
                : Files.readAttributes(dir.resolve(name), BasicFileAttributes.class);
    }

    private boolean leadsSomewhere(String name) throws IOException {
        try {
            followed(name);
            return true;
        } catch (NoSuchFileException e) {
            return false;
        }
    }

    /** A link to nothing yet: writing through it makes the file. One written part-way is removed again. */
    private void writeThroughDanglingLink(String name, byte[] data) throws IOException {
        try {
            writeTo(name, data, Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE));
            replacingForTesting.at("through");
        } catch (IOException | RuntimeException e) {
            try {
                removeMade(name);
            } catch (IOException notRemoved) {
                wrote.putIfAbsent(name, data);   // so it is not reported as never written, and the undo tries again
                e.addSuppressed(notRemoved);
            }
            throw e;
        }
    }

    /** Removes a file the save made; a link it was made through stays. */
    private void removeMade(String name) throws IOException {
        BasicFileAttributes there = attributes(name);
        if (there == null || !there.isSymbolicLink()) {
            remove(name);
        } else if (leadsSomewhere(name)) {
            Path real = dir.resolve(name).toRealPath();
            requireSameTarget(name, Files.readAttributes(real, BasicFileAttributes.class));
            Files.delete(real);
        }
    }

    /** What is at {@code name}, a link not followed; null when nothing is. */
    private BasicFileAttributes attributes(String name) throws IOException {
        try {
            return sds != null
                    ? sds.getFileAttributeView(rel(name), BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).readAttributes()
                    : Files.readAttributes(dir.resolve(name), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    private PosixFileAttributeView permissionsView(String name) {
        return sds != null ? sds.getFileAttributeView(rel(name), PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)
                : Files.getFileAttributeView(dir.resolve(name), PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * The replacement keeps the file's group and permissions, where the file system has them (not Windows). Its owner is
     * whoever the gateway runs as, and ACLs and other hard links of the old file do not follow it.
     */
    private void keepGroupAndPermissions(String from, String to) throws IOException {
        PosixFileAttributeView old = permissionsView(from);
        if (old != null) {
            PosixFileAttributes was = old.readAttributes();
            PosixFileAttributeView fresh = permissionsView(to);
            if (!fresh.readAttributes().group().equals(was.group())) {
                fresh.setGroup(was.group());
            }
            fresh.setPermissions(was.permissions());
        }
    }

    private void writeTo(String name, byte[] data, Set<? extends java.nio.file.OpenOption> options) throws IOException {
        try (var ch = open(name, options)) {
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(data);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
            if (ch instanceof java.nio.channels.FileChannel file) {
                file.force(true);
            }
        }
    }

    private void remove(String name) throws IOException {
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
                left.addAll(wrote.keySet());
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
                    removeMade(name);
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
