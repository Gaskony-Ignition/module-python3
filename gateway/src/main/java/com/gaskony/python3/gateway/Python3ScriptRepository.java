package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.common.gson.Gson;
import com.inductiveautomation.ignition.common.gson.GsonBuilder;
import com.inductiveautomation.ignition.common.gson.JsonElement;
import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.inductiveautomation.ignition.common.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitor;
import java.nio.file.LinkOption;
import java.nio.file.FileVisitResult;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Manages saved Python scripts for the Python 3 Integration module.
 *
 * <p><b>Storage (v4.5.0 — file-backed):</b> each script is a plain, human-editable
 * {@code <Name>.py} file under {@code <dataDir>/python3-integration/scripts/},
 * laid out in folder subdirectories that mirror the script's folder path, with a
 * small sibling {@code <Name>.meta.json} sidecar holding description / author /
 * created-date / version. A {@link WatchService} watches the tree and hot-reloads
 * on any change, so editing a {@code .py} file directly on the gateway (or dropping
 * a new one in) shows up in the Designer within a second — no module restart.</p>
 *
 * <p>The store stays <b>gateway-global</b> (one repository shared by every project
 * and Designer, callable via {@code system.python3.callScript}); it is deliberately
 * not an Ignition project resource. The legacy single {@code index.json} blob is
 * migrated to the per-file layout automatically on first startup.</p>
 *
 * <p>The {@code .py} file is the source of truth and filesystem write access is the
 * trust boundary, so a hand-edited script loads as written.</p>
 */
public class Python3ScriptRepository {

    private static final Logger logger = LoggerFactory.getLogger(Python3ScriptRepository.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String PY_EXT = ".py";
    private static final String META_EXT = ".meta.json";

    /** The scripts folder as configured: {@code <base>/scripts}, which may itself be a symbolic link to a folder. */
    private final Path scriptsPath;

    /**
     * The scripts folder's real path, which every walk, watch and tree check works from. The walk does not follow links, so
     * from a {@code scripts} that is a link it visited the root as a file: no script was listed and none was watched. Set at
     * start, at each rescan and at the start of every save, delete and reload (see {@link #syncRoot}), so a scripts folder
     * made again later, replaced or re-pointed as a link, or a link whose target is removed and made again, is followed too,
     * and a save just after a re-point lands in the new target. Changed only under this object's lock.
     */
    private volatile Path scriptsDirectory;

    /**
     * Why {@link #scriptsPath} does not lead to a folder, as the rest of a sentence that starts with the path ("is a file, not
     * a folder", "is a symbolic link that cannot be followed to a folder (its target is missing)"), or null while it does.
     * While set no script is listed and a save is refused; it stays watched, so it starts working without a restart once it
     * leads to a folder. Changed only under this object's lock.
     */
    private volatile String rootProblem;

    /**
     * The root folder's file key (its inode) when the root was last found, or null if none. A folder swapped in under the same
     * real path (two renames: {@code mv T T.old; mv T.new T}), or an empty one removed and made again, has the same path but a
     * new key; nothing else tells: the old folder's watch key moves away, or is invalidated, with no event.
     */
    private volatile Object rootFileKey;

    /** Why the last scan of the tree failed (the index kept what was loaded before), or null when it succeeded. */
    private volatile String lastScanError;

    /** The module's data folder (data/python3-integration); scripts live in its scripts/ subfolder. */
    public Path getBaseDirectory() {
        return scriptsPath.getParent();
    }

    private final Path legacyIndexFile;

    /** Replaced atomically on each reload; reads always see a consistent snapshot. */
    private volatile Map<String, SavedScript> scriptIndex = new HashMap<>();
    private volatile List<String> nameCollisions = List.of();
    /**
     * Test seam: runs once, on the watcher thread, as a pass starts and before it takes the lock: an event pass as it enters its
     * debounce window, a tick's pass before its rescan. So a test can act inside a pass without a sleep, and count every pass.
     */
    private volatile Runnable debounceHook;

    void setDebounceHookForTesting(Runnable hook) {
        this.debounceHook = hook;
    }

    /** Test seam: runs once, on the watcher thread, for the next event it reads (so a test can make a pass fail part-way). */
    private volatile Runnable eventHook;

    void setEventHookForTesting(Runnable hook) {
        this.eventHook = hook;
    }

    /** Test seam: runs once, on the saving thread, after a save has found the root and before it makes any folder. */
    private volatile Runnable afterRootSyncHook;

    void setAfterRootSyncHookForTesting(Runnable hook) {
        this.afterRootSyncHook = hook;
    }

    /**
     * Test seam: a path the walk treats as unreadable, as if the gateway user could not read it (root reads every folder, so a
     * chmod alone cannot show this in a root test run). A folder it matches fails like a {@code 000} folder, a file like one in
     * a folder that cannot be searched. Used by both the scan and the watcher's registration.
     */
    private volatile Predicate<Path> unreadableForTesting;

    void setUnreadableForTesting(Predicate<Path> unreadable) {
        this.unreadableForTesting = unreadable;
    }

    private WatchService watchService;
    /** The scripts path's parent, watched only for the scripts entry in it (see {@link #watchParents}), with that name. */
    private volatile Map<WatchKey, Set<Path>> parentKeys = Map.of();
    /** Each folder's key, with the folder's file key when it was registered, to tell when the key no longer watches the tree. */
    private final Map<WatchKey, Object> folderKeys = new ConcurrentHashMap<>();
    private static final Object NO_FILE_KEY = new Object();
    private Thread watcherThread;
    /** How often the watcher checks, with no event, whether the scripts path leads somewhere else (see {@link #watchLoop}). */
    private static final long ROOT_CHECK_SECONDS = 2;
    private volatile boolean watching;

    /**
     * Creates a new script repository and starts watching for on-disk changes.
     *
     * @param baseDirectory the base directory for script storage
     * @throws IOException if the directory cannot be created
     */
    public Python3ScriptRepository(Path baseDirectory) throws IOException {
        this(baseDirectory, null);
    }

    /** As above, with the {@link #setUnreadableForTesting} seam already set for the startup scan and watcher. */
    Python3ScriptRepository(Path baseDirectory, Predicate<Path> unreadableForTesting) throws IOException {
        this(baseDirectory, unreadableForTesting, null);
    }

    /** As above, with the {@link #setSaveStepHookForTesting} seam already set, for the legacy migration at start. */
    Python3ScriptRepository(Path baseDirectory, Predicate<Path> unreadableForTesting,
                            java.util.function.Consumer<String> saveStepHook) throws IOException {
        this.unreadableForTesting = unreadableForTesting;
        this.saveStepHook = saveStepHook;
        this.scriptsPath = baseDirectory.toAbsolutePath().resolve("scripts");
        this.legacyIndexFile = scriptsPath.resolve("index.json");

        try {
            Files.createDirectories(scriptsPath);
        } catch (FileAlreadyExistsException e) {
            // a dangling or looping link: the repository still starts, lists nothing and warns once (refreshScriptsDirectory),
            // and the link is watched, so it starts working without a restart once it leads to a folder
            if (!Files.isSymbolicLink(scriptsPath)) {
                throw e;
            }
        }
        refreshScriptsDirectory();

        migrateLegacyIndexIfPresent();
        reloadFromDisk();
        startWatcher();

        logger.info("Python3ScriptRepository initialized at: {} ({} scripts, file-backed, hot-reload on)",
                scriptsDirectory, scriptIndex.size());
    }

    // ========================================================================
    // Public API (unchanged signatures — RPC/REST/nav-tree depend on these)
    // ========================================================================

    /**
     * Saves a Python script to its {@code .py} file plus a {@code .meta.json} sidecar.
     */
    public SavedScript saveScript(String name, String code, String description, String author,
                                  String folderPath, String version) throws IOException {
        return saveScript(name, code, description, author, folderPath, version, null);
    }

    /**
     * As above, and {@code pythonVersion} (for example "3.12") is the interpreter this script runs
     * on when called without an explicit version; blank means the gateway's default Python.
     */
    public SavedScript saveScript(String name, String code, String description, String author,
                                  String folderPath, String version, String pythonVersion) throws IOException {
        return saveScript(name, code, description, author, folderPath, version, pythonVersion, null);
    }

    /**
     * A script's identity is its folder and its name. Names are not case-sensitive within a folder (a Windows
     * file system would not tell them apart either), so a save whose name differs from an existing script's only by
     * case is refused, not treated as a replacement. A save only ever replaces the script at its own folder and name.
     *
     * <p>A move happens only when the caller names the script being moved: {@code previousPath}
     * ({@code "Folder/Name"}, or just the name for the top level). The script is written at the new place and the one
     * at {@code previousPath} is removed. Nothing is ever removed because another script has the same name.</p>
     *
     * @throws ScriptConflictException when the save would collide with a different script, or the destination exists on a move
     */
    public synchronized SavedScript saveScript(String name, String code, String description, String author,
                                  String folderPath, String version, String pythonVersion,
                                  String previousPath) throws IOException {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Script name cannot be empty");
        }
        syncRootAndIndex();   // a save just after the link was re-pointed writes to, and checks against, the new target
        requireUsableRoot();
        Path root = scriptsDirectory;   // the root this save found: the one a refusal names
        Runnable afterSync = afterRootSyncHook;
        if (afterSync != null) {
            afterRootSyncHook = null;
            afterSync.run();
        }
        String cleanName = name.trim();
        String cleanFolder = normalizeFolder(folderPath);
        String now = Instant.now().toString();
        String where = cleanFolder.isEmpty() ? "the top level" : "folder '" + cleanFolder + "'";

        SavedScript atDest = scriptIndex.get(key(cleanFolder, cleanName));
        SavedScript source = null;
        if (previousPath != null && !previousPath.isBlank()) {
            source = scriptIndex.get(key(folderOf(previousPath), nameOf(previousPath)));
            if (source == null) {
                throw new IllegalArgumentException("The script to move, '" + previousPath + "', was not found.");
            }
        }
        boolean samePlace = source != null && source == atDest;
        // A caller that names the script it is renaming may change its case: report -> Report. Anyone else naming a
        // script that differs from an existing one only by case is refused.
        // the same script with the case of its name, or of its folder, changed (report -> Report, Alpha -> alpha)
        boolean caseRename = samePlace && (!atDest.getName().equals(cleanName) || !atDest.getFolderPath().equals(cleanFolder));
        if (atDest != null && !atDest.getName().equals(cleanName) && !caseRename) {
            throw new ScriptConflictException("A script named '" + atDest.getName() + "' already exists in " + where
                + ". Script names are not case-sensitive within a folder: use that exact name to replace it, or choose another name"
                + " (to change the case of this script's own name, rename it from its previous name).");
        }
        if (!caseRename) {
            // A folder is one folder whatever its case: use the spelling already on disk, so "alpha" does not become a second
            // folder next to "Alpha" on a case-sensitive file system. Only a rename that names its source may change the case.
            cleanFolder = canonicalFolder(cleanFolder);
        }
        if (samePlace) {
            source = null;   // same place: an ordinary save (or a case-only rename, handled below)
        }
        if (source != null && atDest != null) {
            throw new ScriptConflictException("Cannot move '" + previousPath + "': a script named '" + atDest.getName()
                + "' already exists in " + where + ".");
        }

        SavedScript basis = atDest != null ? atDest : source;
        String createdDate = basis != null ? basis.getCreatedDate() : now;
        String auth = author != null ? author : "Unknown";
        String ver = version != null ? version : "1.0";
        // A save that does not name a Python (the Designer, an older caller) keeps the one already saved.
        if ((pythonVersion == null || pythonVersion.isBlank()) && basis != null) {
            pythonVersion = basis.getPythonVersion();
        }

        Path dir = resolveFolder(cleanFolder);
        requireNoLinkedFolder(dir);
        Path pyFile = dir.resolve(fileBase(cleanName) + PY_EXT);
        Path metaFile = dir.resolve(fileBase(cleanName) + META_EXT);

        JsonObject meta = new JsonObject();
        meta.addProperty("name", cleanName);
        meta.addProperty("description", description == null ? "" : description);
        meta.addProperty("author", auth);
        meta.addProperty("createdDate", createdDate);
        meta.addProperty("version", ver);
        if (pythonVersion != null && !pythonVersion.isBlank()) {
            meta.addProperty("pythonVersion", pythonVersion.trim());
        }

        // The root can still go (or be swapped) while the files are written. Both files are written through one handle on
        // the folder (on Linux), so they land together wherever it is; if afterwards it is not the folder at this path under
        // the root, or the script is not listed, both are put back as they were and the save is refused.
        PinnedFolder folder = null;
        List<CaseRename> renames = new ArrayList<>();   // what a case-only rename has moved, to give back if the save fails
        Object renamedUnder = caseRename ? identityOf(root) : null;   // the tree those moves were made in
        try {
            try {
                if (caseRename) {
                    // A folder is one folder whatever its case, so a case-only change of the folder renames the folder itself,
                    // with everything in it (other scripts, files that are not scripts), through a temporary name so it also
                    // happens on a case-insensitive file system. Done before the new spelling is created, so a refused rename
                    // leaves no folder.
                    renameFolderCase(normalizeFolder(atDest.getFolderPath()), cleanFolder, renames);
                    saveStep("renamed");
                }
                createBelowRoot(dir);
                saveStep("folders");
                requireInsideTree(dir);
                if (caseRename) {
                    // the script's own files take the new case of its name (never delete then write: a failed write would lose it)
                    moveCaseOnly(dir.resolve(fileBase(atDest.getName()) + PY_EXT), pyFile, renames);
                    moveCaseOnly(dir.resolve(fileBase(atDest.getName()) + META_EXT), metaFile, renames);
                }
                folder = new PinnedFolder(dir, withoutHandleForTesting, noFileKeyForTesting);
                folder.write(pyFile.getFileName().toString(), (code == null ? "" : code).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                saveStep("py");
                folder.write(metaFile.getFileName().toString(), GSON.toJson(meta).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                saveStep("meta");
                reloadFromDisk();
                if (!folder.isAt(resolveFolder(cleanFolder))
                        || (scriptIndex.get(key(cleanFolder, cleanName)) == null && lastScanError == null)) {
                    throw rootGoneWhileSaving(root);
                }
                if (source != null) {
                    saveStep("checked");
                    removeSource(source, dir, folder, root);
                }
            } catch (MovedException e) {
                reloadFromDisk();
                throw e;   // the old copy is already gone: the new one must stay
            } catch (IOException | RuntimeException e) {
                boolean undone = folder == null || folder.restore();
                // a case-only rename is part of the save: once the content is back, so are the old spellings (never in a
                // tree or folder swapped in at this path)
                String kept = undoCaseRenames(renames, undone && renamedUnder != null && renamedUnder.equals(identityOf(root))
                        && (folder == null || folder.isAt(dir)));
                if (folder != null || !renames.isEmpty()) {
                    reloadFromDisk();   // the index shows what is on disk now
                }
                Exception refusal = e instanceof IOException io ? refusalOf(io, folder, undone, dir, root) : e;
                if (!kept.isEmpty()) {
                    String said = refusal.getMessage() + " " + kept;
                    if (refusal instanceof ScriptConflictException) {
                        throw new ScriptConflictException(said);
                    }
                    throw new IOException(said, refusal);
                }
                if (refusal instanceof IOException io) {
                    throw io;
                }
                throw (RuntimeException) refusal;
            }
        } finally {
            if (folder != null) {
                folder.close();
            }
        }

        if (source != null) {
            saveStep("moved");
            reloadFromDisk();
        }

        logger.info("Script saved: {} in folder: '{}' -> {}{}", cleanName, cleanFolder, pyFile.getFileName(),
                source != null ? " (moved from " + previousPath + ")" : "");
        if (lastScanError != null) {
            // written, in the right folder, but the tree could not be read to list it: say so. The index may still hold the
            // script as it was before, which is not what is on disk now, so it is never the answer.
            throw new IOException("Saved to " + pyFile + ", but the scripts folder could not be read to list it ("
                + lastScanError + "): it is listed once it can be read.");
        }
        SavedScript saved = scriptIndex.get(key(cleanFolder, cleanName));
        if (saved == null && source != null) {
            throw new IOException("The script was moved from '" + previousPath + "', but the scripts folder " + root
                + " changed while saving, and it is not listed now: look for it in the folder that was at " + root + ".");
        }
        if (saved == null) {
            throw rootGoneWhileSaving(root);   // the root went after the check: what was saved is no longer listed
        }
        return saved;
    }

    /** What a save that failed at {@code e} tells its caller, given what became of the files it wrote. */
    private IOException refusalOf(IOException e, PinnedFolder folder, boolean undone, Path dir, Path root) {
        if (folder != null) {
            if (!undone && folder.swapped()) {
                // the folder written is the one that changed: the root may not have
                return new IOException("The save was refused (the folder " + dir + " changed while saving), and what"
                    + " it wrote could not be put back: " + folder.left() + " left as written in the folder that"
                    + " was at " + dir + " when it wrote them.", e);
            }
            String unwritten = folder.neverWritten().isEmpty() ? ""
                : String.join(", ", folder.neverWritten()) + " was never written";
            if (!undone) {
                // its own undo failed: the save is split, and the caller must know which files are not as they were
                return new IOException("The save failed (" + e + "), and putting back what it wrote failed"
                    + " too: " + String.join(", ", folder.left()) + " (in " + dir + ")"
                    + (unwritten.isEmpty() ? "" : "; " + unwritten) + ".", e);
            }
            if (!unwritten.isEmpty() && !(e instanceof NoSuchFileException)) {
                // a file the save could not open for writing: say so, so nobody goes looking for half of it
                String undoneFiles = folder.undoneText();
                return new IOException("The save failed (" + e + "): " + unwritten
                    + (undoneFiles.isEmpty() ? "." : ", and " + undoneFiles + "."), e);
            }
        }
        if (e instanceof NoSuchFileException) {
            return rootGoneWhileSaving(root);
        }
        return e;
    }

    /**
     * A move's last step: removes the old copy, through a handle on its folder opened first, and only while the folder written
     * is still at its path. Then the old copy's folder is the one in the tree written to, whatever moves after; by path, a swap
     * in between removed another tree's copy.
     */
    private void removeSource(SavedScript source, Path dir, PinnedFolder written, Path root) throws IOException {
        Path oldDir = resolveFolder(normalizeFolder(source.getFolderPath()));
        String was = source.getFolderPath().isEmpty() ? source.getName() : source.getFolderPath() + "/" + source.getName();
        PinnedFolder from;
        try {
            from = new PinnedFolder(oldDir, withoutHandleForTesting, noFileKeyForTesting);
        } catch (NoSuchFileException e) {
            if (written.isAt(dir)) {
                // its folder was removed out of band, not the scripts folder
                throw new IOException("Nothing was saved: the script to move, '" + was + "', is no longer there.");
            }
            throw rootGoneWhileSaving(root);
        }
        try (from) {
            if (!written.isAt(dir) || !from.isAt(oldDir)) {
                throw rootGoneWhileSaving(root);
            }
            from.delete(fileBase(source.getName()) + PY_EXT);
            // the old .py is gone: from here the move has happened, and nothing may undo the new copy
            try {
                from.delete(fileBase(source.getName()) + META_EXT);
            } catch (IOException e) {
                throw new MovedException("The script was moved from '" + was + "', but the old copy's "
                    + fileBase(source.getName()) + META_EXT + " could not be removed (" + e + "): remove it by hand.");
            }
            if (from.isAt(oldDir)) {
                try {
                    // a folder renamed or emptied by moves is not left behind as an empty directory
                    removeEmptyFolders(oldDir, dir);
                } catch (IOException e) {
                    logger.warn("Moved script '{}', but could not remove its old folder {}: {}", was, oldDir, e.toString());
                }
            }
        }
    }

    /** A move that has removed the old copy's script, so its new copy is kept whatever fails after. */
    private static final class MovedException extends IOException {
        MovedException(String message) {
            super(message);
        }
    }

    /**
     * Test seam: a folder with no file key, as on Windows, so the save tells one folder from another by its creation time
     * (on Linux the JDK reads the birth time, which a folder keeps as it is written to).
     */
    private volatile boolean noFileKeyForTesting;

    void setNoFileKeyForTesting(boolean none) {
        this.noFileKeyForTesting = none;
    }

    /** Test seam: write through paths, as where the JDK has no {@link SecureDirectoryStream} (Windows, macOS). */
    private volatile boolean withoutHandleForTesting;

    void setWithoutHandleForTesting(boolean without) {
        this.withoutHandleForTesting = without;
    }

    /**
     * One folder a save writes into, held open: on Linux a {@link SecureDirectoryStream}, so every write and every undo goes to
     * that folder even if it is renamed meanwhile. Where the JDK has none (Windows, macOS) it goes by path, checking before each
     * write that the folder there is still the one first found, and it never undoes by path once it is not: it leaves the
     * files and says where. A folder is told by its file key, or where there is none (Windows) by its creation time. It keeps
     * each file's content from before the save, to put it back.
     */
    private static final class PinnedFolder implements java.io.Closeable {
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
            try (var ch = open(name, Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING))) {
                wrote.putIfAbsent(name, data);   // opened, so truncated: from here the file has been written to
                java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(data);
                while (buf.hasRemaining()) {
                    ch.write(buf);
                }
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

    /** Test seam: runs on the saving thread at each step of a save's writes ("halfway" and "merging" within a case-only folder rename, "renamed" after it, "folders", "py", "meta"; for a move "checked" and "moved"; "emptying" before a move or a delete removes an emptied folder). */
    private volatile java.util.function.Consumer<String> saveStepHook;

    void setSaveStepHookForTesting(java.util.function.Consumer<String> hook) {
        this.saveStepHook = hook;
    }

    private void saveStep(String step) {
        java.util.function.Consumer<String> hook = saveStepHook;
        if (hook != null) {
            hook.accept(step);
        }
    }

    /**
     * Creates a script only if nothing is at that folder and name (any case): the check and the write happen under one
     * lock, so two callers cannot both create it and the second one never replaces the first one's script.
     *
     * @throws ScriptConflictException when a script is already there
     */
    public synchronized SavedScript createScript(String name, String code, String description, String author,
                                                 String folderPath, String version, String pythonVersion) throws IOException {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Script name cannot be empty");
        }
        syncRootAndIndex();
        SavedScript there = scriptIndex.get(key(normalizeFolder(folderPath), name.trim()));
        if (there != null) {
            String where = there.getFolderPath().isEmpty() ? "the top level" : "folder '" + there.getFolderPath() + "'";
            throw new ScriptConflictException("A script named '" + there.getName() + "' already exists in " + where
                + ". Nothing was changed: open it to edit it, or choose another name.");
        }
        return saveScript(name, code, description, author, folderPath, version, pythonVersion, null);
    }

    private String canonicalFolder(String folder) {
        if (folder.isEmpty()) {
            return folder;
        }
        // match each leading segment path: the longest existing spelling of this folder or of its parents
        String[] parts = folder.split("/");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String prefix = String.join("/", java.util.Arrays.copyOfRange(parts, 0, i + 1));
            String spelling = null;
            for (SavedScript sc : scriptIndex.values()) {
                String f = sc.getFolderPath();
                if (f.equalsIgnoreCase(prefix) || (f.length() > prefix.length() && f.substring(0, prefix.length()).equalsIgnoreCase(prefix) && f.charAt(prefix.length()) == '/')) {
                    spelling = f.substring(0, prefix.length());
                    break;
                }
            }
            out.append(i == 0 ? "" : "/").append(spelling != null ? spelling.substring(spelling.lastIndexOf('/') + 1) : parts[i]);
        }
        return out.toString();
    }

    /**
     * The version stamp an editor holds: a SHA-256 of the script's code, description and Python version. A save that sends
     * it is refused if any of them has changed since.
     */
    public static String hashOf(SavedScript s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(stampOf(s).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // SHA-256 is in every JRE
        }
    }

    private static String stampOf(SavedScript s) {
        // each field length-prefixed, so no two different scripts give the same text
        StringBuilder b = new StringBuilder();
        for (String f : new String[] {s.getCode(), s.getDescription(), s.getPythonVersion()}) {
            String v = f == null ? "" : f;
            b.append(v.length()).append(':').append(v);
        }
        return b.toString();
    }

    /** An {@code expectedHash} of {@value} overwrites whatever is there, but the script must still be there. */
    public static final String ANY_VERSION = "*";

    /**
     * Saves over the script the editor loaded, but only if it is still what the editor loaded ({@code expectedHash} is
     * {@link #hashOf} of what it opened). If another person saved since, or the script was renamed, moved or deleted, the
     * save is refused and nothing is written. The check and the write are one locked step.
     *
     * @throws ScriptConflictException when the script changed or is no longer there
     */
    public synchronized SavedScript saveScriptIfUnchanged(String expectedHash, String name, String code, String description,
                                                          String author, String folderPath, String version,
                                                          String pythonVersion) throws IOException {
        syncRootAndIndex();
        SavedScript there = scriptIndex.get(key(normalizeFolder(folderPath), name == null ? "" : name.trim()));
        if (there == null) {
            throw new ScriptConflictException("'" + name + "' is no longer there: it was renamed, moved or deleted since you opened it. "
                + "Nothing was saved. Use Save As to keep your code.");
        }
        String asked = name == null ? "" : name.trim();
        String askedFolder = normalizeFolder(folderPath);
        if (!there.getName().equals(asked) || !there.getFolderPath().equals(askedFolder)) {
            // the same script, renamed elsewhere with only the case changed (report -> Report): not someone else's script
            String now = there.getFolderPath().isEmpty() ? there.getName() : there.getFolderPath() + "/" + there.getName();
            throw new ScriptConflictException("'" + (askedFolder.isEmpty() ? asked : askedFolder + "/" + asked)
                + "' is no longer there: it was renamed to '" + now + "' since you opened it. Nothing was saved. "
                + "Open '" + now + "' to edit it, or use Save As to keep your code.");
        }
        if (expectedHash != null && !ANY_VERSION.equals(expectedHash) && !expectedHash.equals(hashOf(there))) {
            throw new ScriptConflictException("'" + there.getName() + "' was changed by someone else since you opened it. "
                + "Nothing was saved. Reload it to see their change, or overwrite it with yours.");
        }
        return saveScript(name, code, description, author, folderPath, version, pythonVersion, null);
    }

    /** One step of a case-only rename that has happened: {@code from} is now {@code to}, or was merged into it. */
    private record CaseRename(Path from, Path to, boolean merged) {
    }

    /** What tells the folder at a path from another put there: its file key, else its creation time; null if unreadable. */
    private Object identityOf(Path folder) {
        try {
            BasicFileAttributes a = Files.readAttributes(folder, BasicFileAttributes.class);
            return a.fileKey() != null && !noFileKeyForTesting ? a.fileKey() : a.creationTime();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Moves a file to a name that differs only by case; a case-insensitive file system needs a step through a temporary name.
     * Each move is noted in {@code done} as it happens, so a failure between the two leaves nothing unaccounted for.
     */
    private static void moveCaseOnly(Path from, Path to, List<CaseRename> done) throws IOException {
        if (!Files.exists(from) || from.equals(to)) {
            return;
        }
        // on a case-insensitive file system `to` exists because it is `from`: its exact name is not listed in the folder
        // (isSameFile cannot tell: a FUSE file system may give the two spellings different inode numbers)
        if (Files.exists(to) && !hasEntryNamed(to.getParent(), to.getFileName().toString())) {
            Path tmp = from.resolveSibling(from.getFileName() + ".renaming");
            Files.move(from, tmp);
            done.add(new CaseRename(from, tmp, false));
            Files.move(tmp, to);
            done.set(done.size() - 1, new CaseRename(from, to, false));
        } else {
            Files.move(from, to);
            done.add(new CaseRename(from, to, false));
        }
    }

    /**
     * Renames each folder segment whose spelling differs only by case ({@code Alpha/Reports} to {@code alpha/reports}) as a
     * whole directory, through a temporary name. If the new spelling already exists as a separate directory (a case-sensitive
     * file system holding both), the old one's entries are moved in, and anything that would clash is refused before
     * anything moves.
     */
    private void renameFolderCase(String oldFolder, String newFolder, List<CaseRename> done) throws IOException {
        if (oldFolder.equals(newFolder) || oldFolder.isEmpty()) {
            return;
        }
        String[] o = oldFolder.split("/");
        String[] n = newFolder.split("/");
        checkFolderCaseRename(o, n);
        Path parent = scriptsDirectory;
        for (int i = 0; i < o.length && i < n.length; i++) {
            Path from = parent.resolve(o[i]);
            Path to = parent.resolve(n[i]);
            if (!o[i].equals(n[i]) && o[i].equalsIgnoreCase(n[i]) && Files.isDirectory(from)) {
                if (!Files.exists(to) || !hasEntryNamed(parent, n[i])) {
                    // no separate folder of that exact spelling: on a case-insensitive file system `to` is `from` itself
                    Path tmp = parent.resolve(o[i] + ".renaming-" + System.nanoTime());
                    Files.move(from, tmp);
                    done.add(new CaseRename(from, tmp, false));
                    saveStep("halfway");
                    Files.move(tmp, to);
                    done.set(done.size() - 1, new CaseRename(from, to, false));
                } else {
                    mergeInto(from, to, done);
                }
            }
            parent = to;
        }
    }

    /**
     * Gives a refused case-only rename its old spellings back, last move first. Two folders made into one stay one: which
     * entry came from which is not kept.
     *
     * @param may whether renaming back is safe: the content is as it was, and the folder written is still the one at its path
     * @return what keeps its new spelling, as a sentence for the caller; empty when everything has its old one again
     */
    private String undoCaseRenames(List<CaseRename> done, boolean may) {
        List<String> kept = new ArrayList<>();
        for (int i = done.size() - 1; i >= 0; i--) {
            CaseRename r = done.get(i);
            String now = r.to().getFileName().toString();
            String was = r.from().getFileName().toString();
            if (r.merged()) {
                kept.add("folders " + was + " and " + now + " stay merged as " + now);
                continue;
            }
            if (may) {
                try {
                    if (!Files.exists(r.to())) {
                        throw new NoSuchFileException(r.to().toString());
                    }
                    moveCaseOnly(r.to(), r.from(), new ArrayList<>());
                    continue;
                } catch (IOException e) {
                    logger.warn("A refused save could not rename {} back to {}: {}", r.to(), was, e.toString());
                }
            }
            kept.add(now + " was not renamed back to " + was);
        }
        return kept.isEmpty() ? "" : "The case change was not all undone: " + String.join("; ", kept) + ".";
    }

    /**
     * Refuses a case-only folder rename before anything moves, if any level would have to merge two folders that both
     * hold an entry of the same name. It follows the folders as they will be after each level: a level that merges reads
     * on from both spellings. The message names the two folders that clash, as they are on disk.
     */
    private void checkFolderCaseRename(String[] o, String[] n) throws IOException {
        java.util.List<Path> parents = java.util.List.of(scriptsDirectory);
        for (int i = 0; i < o.length && i < n.length; i++) {
            java.util.List<Path> from = new java.util.ArrayList<>();
            java.util.List<Path> to = new java.util.ArrayList<>();
            for (Path p : parents) {
                if (Files.isDirectory(p) && hasEntryNamed(p, o[i])) {
                    from.add(p.resolve(o[i]));
                }
                if (!o[i].equals(n[i]) && Files.isDirectory(p) && hasEntryNamed(p, n[i])) {
                    to.add(p.resolve(n[i]));
                }
            }
            if (!to.isEmpty() && !from.isEmpty()) {
                java.util.Set<String> there = new java.util.HashSet<>();
                for (Path t : to) {
                    try (var s = Files.list(t)) {
                        s.forEach(e -> there.add(e.getFileName().toString()));
                    }
                }
                for (Path f : from) {
                    try (var s = Files.list(f)) {
                        for (Path e : s.toList()) {
                            if (there.contains(e.getFileName().toString())) {
                                throw new ScriptConflictException("Cannot rename folder '" + rel(f) + "' to '" + rel(to.get(0))
                                    + "': both exist and '" + e.getFileName() + "' is in each. Nothing was moved.");
                            }
                        }
                    }
                }
            }
            java.util.List<Path> next = new java.util.ArrayList<>(from);
            next.addAll(to);
            parents = next;
        }
    }

    private String rel(Path p) {
        return scriptsDirectory.relativize(p).toString().replace('\\', '/');
    }

    /** Whether {@code dir} lists an entry spelled exactly {@code name} (case and all). */
    private static boolean hasEntryNamed(Path dir, String name) throws IOException {
        try (var s = Files.list(dir)) {
            return s.anyMatch(p -> p.getFileName().toString().equals(name));
        }
    }

    /**
     * Moves every entry of {@code from} into {@code to}, refusing first (nothing moved) if any name is taken there. A merge
     * that fails partway leaves each moved entry noted in {@code done}; a finished one is noted as a merge.
     */
    private void mergeInto(Path from, Path to, List<CaseRename> done) throws IOException {
        java.util.List<Path> entries;
        try (var s = Files.list(from)) {
            entries = s.toList();
        }
        for (Path e : entries) {
            if (Files.exists(to.resolve(e.getFileName().toString()))) {
                throw new ScriptConflictException("Cannot rename folder '" + from.getFileName() + "' to '" + to.getFileName()
                    + "': both exist and '" + e.getFileName() + "' is in each. Nothing was moved.");
            }
        }
        int before = done.size();
        for (Path e : entries) {
            Path moved = to.resolve(e.getFileName().toString());
            Files.move(e, moved);
            done.add(new CaseRename(e, moved, false));
            saveStep("merging");
        }
        Files.delete(from);
        done.subList(before, done.size()).clear();
        done.add(new CaseRename(from, to, true));
    }

    /** Removes {@code from} and its parents while they are empty, stopping at the scripts root and at {@code keep}. */
    private void removeEmptyFolders(Path from, Path keep) throws IOException {
        Path d = from;
        while (d != null && d.startsWith(scriptsDirectory) && !d.equals(scriptsDirectory) && Files.isDirectory(d)
                && !(Files.exists(keep) && Files.isSameFile(d, keep))) {
            try (var s = Files.list(d)) {
                if (s.findAny().isPresent()) {
                    return;
                }
            }
            saveStep("emptying");
            Files.delete(d);
            d = d.getParent();
        }
    }

    public SavedScript saveScript(String name, String code, String description) throws IOException {
        return saveScript(name, code, description, "Unknown", "", "1.0");
    }

    /**
     * Loads a saved script by name. The {@code .py} file is the source of truth, so a
     * hand-edited script loads as written (filesystem access is the trust boundary).
     */
    public SavedScript loadScript(String name) {
        SavedScript script = find(name);
        if (script == null) {
            logger.warn("Script not found: {}", name);
        }
        return script;
    }

    /**
     * Resolves {@code "Folder/Name"} exactly; a bare name means the top level, else the one script with that name
     * anywhere. When several folders have a script of that name it is ambiguous and the caller must say which.
     */
    private SavedScript find(String nameOrPath) {
        if (nameOrPath == null || nameOrPath.trim().isEmpty()) {
            return null;
        }
        String p = nameOrPath.replaceAll("^/+|/+$", "").trim();
        // a leading slash says "the top level, exactly"; Folder/Name is exact; a bare name may be found in a folder
        if (nameOrPath.trim().startsWith("/") || p.indexOf('/') >= 0) {
            return scriptIndex.get(key(folderOf(p), nameOf(p)));
        }
        SavedScript top = scriptIndex.get(key("", p));
        if (top != null) {
            return top;
        }
        List<SavedScript> same = scriptIndex.values().stream()
                .filter(s -> fileBase(s.getName()).equalsIgnoreCase(fileBase(p))).collect(Collectors.toList());
        if (same.size() > 1) {
            throw new ScriptConflictException("There is more than one script named '" + p + "' ("
                + same.stream().map(s -> s.getFolderPath().isEmpty() ? "top level" : s.getFolderPath()).sorted().collect(Collectors.joining(", "))
                + "). Say which: use Folder/Name.");
        }
        return same.isEmpty() ? null : same.get(0);
    }

    private static String folderOf(String path) {
        String p = path.replaceAll("^/+|/+$", "").trim();
        int i = p.lastIndexOf('/');
        return i < 0 ? "" : p.substring(0, i);
    }

    private static String nameOf(String path) {
        String p = path.replaceAll("^/+|/+$", "").trim();
        return p.substring(p.lastIndexOf('/') + 1);
    }

    /** Index key: the folder and the file name, both compared without regard to case. */
    private String key(String folder, String name) {
        return normalizeFolder(folder).toLowerCase() + "\u0000" + fileBase(name).toLowerCase();
    }

    /**
     * Loads a saved script by path (supports folder hierarchy), e.g.
     * {@code "Folder/Sub/My Script"}; a leading slash is optional.
     */
    public SavedScript loadScriptByPath(String scriptPath) {
        if (scriptPath == null || scriptPath.trim().isEmpty()) {
            logger.warn("Script path is empty");
            return null;
        }
        String p = scriptPath.replaceAll("^/+|/+$", "").trim();
        SavedScript s = scriptIndex.get(key(folderOf(p), nameOf(p)));
        if (s == null) {
            logger.warn("Script not found by path: {}", scriptPath);
        }
        return s;
    }

    public List<ScriptMetadata> listScripts() {
        return scriptIndex.values().stream()
                .map(s -> new ScriptMetadata(s.getId(), s.getName(), s.getDescription(),
                        s.getAuthor(), s.getCreatedDate(), s.getLastModified(),
                        s.getFolderPath(), s.getVersion()).withPythonVersion(s.getPythonVersion()))
                .collect(Collectors.toList());
    }

    /** Deletes a saved script's {@code .py} and {@code .meta.json} files, under the lock a save holds (it may remove the folder). */
    public synchronized boolean deleteScript(String name) throws IOException {
        syncRootAndIndex();
        SavedScript script = find(name);
        if (script == null) {
            logger.warn("Script not found for deletion: {}", name);
            return false;
        }
        Path dir = resolveFolder(script.getFolderPath());
        Files.deleteIfExists(dir.resolve(fileBase(script.getName()) + PY_EXT));
        Files.deleteIfExists(dir.resolve(fileBase(script.getName()) + META_EXT));
        removeEmptyFolders(dir, scriptsDirectory);   // a folder whose last script was deleted goes with it
        reloadFromDisk();
        logger.info("Script deleted: {}", name);
        return true;
    }

    public boolean exists(String name) {
        try {
            return find(name) != null;
        } catch (ScriptConflictException e) {
            return true;
        }
    }

    public int getScriptCount() {
        return scriptIndex.size();
    }

    /** Stops the filesystem watcher. Call from the module shutdown path. */
    public void close() {
        watching = false;
        if (watcherThread != null) {
            watcherThread.interrupt();
        }
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException e) {
                logger.debug("Error closing script watch service: {}", e.getMessage());
            }
        }
        logger.info("Python3ScriptRepository watcher stopped");
    }

    // ========================================================================
    // Disk <-> memory
    // ========================================================================

    /**
     * Points {@link #scriptsDirectory} at the scripts folder's real path, or at the configured path while it does not exist
     * (a scan of a missing root finds nothing). Keys registered under an earlier real path then fail the tree check and are
     * cancelled, and the re-register that follows watches the folder the path names now. A link that cannot be followed is
     * warned about once, when it becomes so. True when the root changed.
     */
    private synchronized boolean refreshScriptsDirectory() {
        Object[] now = resolveRoot();
        Path real = (Path) now[0];
        String problem = (String) now[1];
        Object fileKey = now[2];
        if (problem != null && rootProblem == null) {
            logger.warn("The scripts folder {} {}: no saved script is listed and a save is refused until it leads to a folder."
                + " It is watched, and is picked up without a restart once it does.", scriptsPath, problem);
        }
        rootProblem = problem;
        boolean moved = false;
        if (!real.equals(scriptsDirectory)) {
            if (scriptsDirectory != null) {
                logger.info("Scripts folder {} is now {}", scriptsPath, real);
            }
            scriptsDirectory = real;
            moved = true;
        } else if (!java.util.Objects.equals(fileKey, rootFileKey)) {
            if (fileKey != null && rootFileKey != null) {
                // not when the folder is only removed (no key now) or made (no key before): it is not another folder then
                logger.info("Scripts folder {} ({}) was replaced by another folder", scriptsPath, real);
            }
            moved = true;
        }
        rootFileKey = fileKey;
        return moved;
    }

    /**
     * What the scripts path leads to now: its real path and the folder's file key, or the configured path and why it does not
     * lead to a folder (a file is there, or a link's target is missing, loops, or is a file). A plain scripts folder that is
     * missing is no problem: a save makes it. Changes nothing.
     */
    private Object[] resolveRoot() {
        boolean link = Files.isSymbolicLink(scriptsPath);
        try {
            Path real = scriptsPath.toRealPath();
            BasicFileAttributes a = Files.readAttributes(real, BasicFileAttributes.class);
            if (!a.isDirectory()) {
                return new Object[] {scriptsPath,
                    link ? "is a symbolic link that cannot be followed to a folder (it leads to a file, not a folder)"
                         : "is a file, not a folder", null};
            }
            return new Object[] {real, null, a.fileKey()};
        } catch (IOException e) {
            String problem = null;
            if (link) {
                problem = "is a symbolic link that cannot be followed to a folder ("
                    + (e instanceof NoSuchFileException ? "its target is missing"
                    : e instanceof FileSystemException && ((FileSystemException) e).getReason() != null
                    ? ((FileSystemException) e).getReason() : e.toString()) + ")";
            }
            return new Object[] {scriptsPath, problem, null};
        }
    }

    /**
     * Whether the scripts path now leads somewhere else than the root in use, to another folder at the same real path, or
     * fails (or stops failing) differently.
     */
    private boolean rootMoved() {
        Object[] now = resolveRoot();
        return !now[0].equals(scriptsDirectory) || !java.util.Objects.equals(now[1], rootProblem)
            || !java.util.Objects.equals(now[2], rootFileKey);
    }

    /**
     * Brings the root up to date, and when it moved, watches the new tree and the scripts path's parent, under the lock. Run
     * at the start of every save, delete and reload: the watcher's pass alone came 250 ms or more after a re-point, and a link
     * whose target was removed and made again was never reported to it.
     */
    private synchronized boolean syncRoot() {
        boolean moved = refreshScriptsDirectory();
        if (moved) {
            rewatch();
        }
        return moved;
    }

    /** {@link #syncRoot}, and the index scanned again when the root moved, so a save's checks see the scripts there now. */
    private synchronized void syncRootAndIndex() {
        if (syncRoot()) {
            scanIntoIndex();
        }
    }

    /**
     * Cancels the keys outside the tree, watches every folder of it and the scripts path's parent. A no-op before the watcher
     * has started or after close(): a close landing part-way is a shutdown, so a save or delete in flight still completes.
     */
    private synchronized void rewatch() {
        if (watchService == null || !watching) {
            return;
        }
        try {
            cancelKeysOutsideTheTree();
            try {
                registerAll(scriptsDirectory);
            } catch (IOException e) {
                logger.debug("Re-register before reload failed: {}", e.getMessage());
            }
            try {
                watchParents();
            } catch (IOException e) {
                logger.debug("Re-watching the scripts folder's parent failed: {}", e.getMessage());
            }
        } catch (ClosedWatchServiceException e) {
            logger.debug("Script watch service closed while re-registering");
        }
    }

    /** Refuses a save while the scripts path does not lead to a folder, with what is wrong, before anything is written. */
    private void requireUsableRoot() throws IOException {
        String problem = rootProblem;
        if (problem != null) {
            throw new IOException("Nothing was saved: the scripts folder " + scriptsPath + " " + problem
                + ". Point it at a folder, or replace it with one.");
        }
    }

    /**
     * Refuses a save into a folder of the tree that is itself a symbolic link (or below one), before anything is created: the
     * write would land outside the tree, be reported as saved, and never be listed, since the walk does not follow links.
     */
    private void requireNoLinkedFolder(Path dir) throws IOException {
        Path p = scriptsDirectory;
        for (Path seg : scriptsDirectory.relativize(dir)) {
            if (seg.toString().isEmpty()) {
                continue;
            }
            p = p.resolve(seg);
            if (Files.isSymbolicLink(p)) {
                // refused wherever it points: the scan does not follow links, so a script saved through one is not listed at
                // the folder it was saved to (inside the tree it would appear under the link's target instead)
                throw new IOException("Nothing was saved: folder '" + rel(p) + "' is a symbolic link, and the scan does not"
                    + " follow links, so a script saved there would not be listed in it. Save it in another folder, or replace"
                    + " the link with a folder.");
            }
            if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
                return;   // the rest is made by the save, as folders
            }
        }
    }

    /**
     * Makes {@code dir}'s folders below the root, never the root itself, except for a plain (not linked) scripts folder that is
     * missing. A linked target removed or renamed away after the save found it (the first half of {@code mv T T.old;
     * mv T.new T}) was made again, empty, by {@code Files.createDirectories}: the script went into a stray folder and the
     * deploy's second rename failed or nested. Such a save is now refused, and writes nothing.
     */
    private void createBelowRoot(Path dir) throws IOException {
        Path root = scriptsDirectory;
        if (!Files.isDirectory(root)) {
            if (Files.isSymbolicLink(scriptsPath) || !root.equals(scriptsPath)) {
                throw rootGoneWhileSaving(root);
            }
            Files.createDirectories(scriptsPath);   // a plain scripts folder: the module's own, made as at start
        }
        Path p = root;
        for (Path seg : root.relativize(dir)) {
            if (seg.toString().isEmpty()) {
                continue;
            }
            p = p.resolve(seg);
            try {
                Files.createDirectory(p);
            } catch (FileAlreadyExistsException e) {
                if (!Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                    throw e;
                }
            } catch (NoSuchFileException e) {
                throw rootGoneWhileSaving(root);   // the root went between the check and this folder
            }
        }
    }

    private IOException rootGoneWhileSaving(Path root) {
        return new IOException("Nothing was saved: the scripts folder " + scriptsPath + " (" + root + ") was moved or removed"
            + " while saving, and a save does not make it again. Save again once it is back.");
    }

    /** After the folder is made: its real path must be inside the real root (a link put in its place meanwhile is refused). */
    private void requireInsideTree(Path dir) throws IOException {
        if (!dir.toRealPath().startsWith(scriptsDirectory.toRealPath())) {
            throw new IOException("Nothing was saved: folder '" + rel(dir) + "' leads outside the scripts folder "
                + scriptsDirectory + " (a symbolic link along it), and a script saved there would not be listed. Save it in"
                + " another folder, or replace the link with a folder.");
        }
    }

    /** Rebuilds the in-memory index by scanning every {@code .py} file under the tree, from the root the scripts path names now. */
    private synchronized void reloadFromDisk() {
        syncRoot();
        scanIntoIndex();
    }

    private synchronized void scanIntoIndex() {
        Map<String, SavedScript> rebuilt = new HashMap<>();
        Map<String, String> fileOf = new HashMap<>();
        List<String> collisions = new ArrayList<>();
        try {
            if (Files.exists(scriptsDirectory)) {
                // sorted, so which of two clashing files is kept does not depend on the file system's listing order
                pyFilesUnder(scriptsDirectory).stream().sorted()
                          .forEach(py -> {
                              try {
                                  SavedScript s = readScriptFile(py);
                                  if (s != null) {
                                      String k = key(s.getFolderPath(), s.getName());
                                      String rel = scriptsDirectory.relativize(py).toString().replace('\\', '/');
                                      if (rebuilt.containsKey(k)) {
                                          String msg = "Two script files in one folder differ only by case, and names are not case-sensitive: '"
                                              + fileOf.get(k) + "' is used and '" + rel + "' is hidden. Rename or remove one of them.";
                                          collisions.add(msg);
                                          logger.warn(msg);
                                      } else {
                                          rebuilt.put(k, s);
                                          fileOf.put(k, rel);
                                      }
                                  }
                              } catch (NoSuchFileException e) {
                                  // removed between the listing and the read: it is gone, not unreadable
                              } catch (Exception e) {
                                  logger.warn("Skipping unreadable script {}: {}", py, e.getMessage());
                              }
                          });
            }
        } catch (IOException e) {
            // never publish what a failed scan found: that would hide every script it did not reach
            logger.error("Failed to scan scripts directory {}, keeping the scripts already loaded", scriptsDirectory, e);
            lastScanError = e.toString();
            return;
        }
        lastScanError = null;
        this.scriptIndex = rebuilt;
        this.nameCollisions = List.copyOf(collisions);
    }

    /**
     * Every {@code .py} file under {@code root}. A folder or file removed while the walk is under way is skipped, not an
     * error: {@code Files.walk} threw an {@link java.io.UncheckedIOException} for it, which escaped {@code catch (IOException)},
     * failed the save that was rescanning and ended the watcher thread for good (no out-of-band change was seen again).
     * A folder or file below the root that cannot be read is warned about and skipped, like an unreadable script, and the rest
     * of the tree is still scanned; only a root that cannot be read fails the scan.
     */
    private List<Path> pyFilesUnder(Path root) throws IOException {
        List<Path> found = new ArrayList<>();
        walk(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (file.toString().endsWith(PY_EXT)) {
                    found.add(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException {
                if (e instanceof NoSuchFileException) {
                    return FileVisitResult.CONTINUE;
                }
                if (file.equals(root)) {
                    throw e;
                }
                logger.warn("Skipping unreadable {}: {}", file, e.toString());
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                if (e != null && !(e instanceof NoSuchFileException)) {
                    if (dir.equals(root)) {
                        throw e;
                    }
                    logger.warn("Skipping the rest of unreadable folder {}: {}", dir, e.toString());
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return found;
    }

    /**
     * {@link Files#walkFileTree}, but a path the {@link #unreadableForTesting} seam matches fails the way the JDK walker reports
     * one it cannot read: {@code visitFileFailed} with an {@link AccessDeniedException}, and a folder's subtree is not entered.
     */
    private void walk(Path root, FileVisitor<Path> visitor) throws IOException {
        Predicate<Path> unreadable = unreadableForTesting;
        if (unreadable == null) {
            Files.walkFileTree(root, visitor);
            return;
        }
        Files.walkFileTree(root, new FileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (unreadable.test(dir)) {
                    FileVisitResult r = visitor.visitFileFailed(dir, new AccessDeniedException(dir.toString()));
                    return r == FileVisitResult.CONTINUE ? FileVisitResult.SKIP_SUBTREE : r;
                }
                return visitor.preVisitDirectory(dir, attrs);
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (unreadable.test(file)) {
                    return visitor.visitFileFailed(file, new AccessDeniedException(file.toString()));
                }
                return visitor.visitFile(file, attrs);
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException {
                return visitor.visitFileFailed(file, e);
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                return visitor.postVisitDirectory(dir, e);
            }
        });
    }

    /** Files hidden because another file in the same folder differs from them only by case; shown on Diagnostics. */
    public List<String> getNameCollisions() {
        return nameCollisions;
    }

    /** Reads one {@code .py} file (+ optional {@code .meta.json}) into a SavedScript. */
    private SavedScript readScriptFile(Path pyFile) throws IOException {
        String fileBase = pyFile.getFileName().toString();
        fileBase = fileBase.substring(0, fileBase.length() - PY_EXT.length());

        Path rel = scriptsDirectory.relativize(pyFile.getParent());
        String folderPath = rel.toString().replace('\\', '/');
        if (folderPath.equals(".")) {
            folderPath = "";
        }

        String code = Files.readString(pyFile);

        String name = fileBase;
        String description = "";
        String author = "Unknown";
        String createdDate = fileTime(pyFile);
        String version = "1.0";
        String pythonVersion = null;

        Path metaFile = pyFile.getParent().resolve(fileBase + META_EXT);
        if (Files.exists(metaFile)) {
            try {
                JsonObject meta = JsonParser.parseString(Files.readString(metaFile)).getAsJsonObject();
                if (meta.has("name")) {
                    name = meta.get("name").getAsString();
                }
                if (meta.has("description")) {
                    description = meta.get("description").getAsString();
                }
                if (meta.has("author")) {
                    author = meta.get("author").getAsString();
                }
                if (meta.has("createdDate")) {
                    createdDate = meta.get("createdDate").getAsString();
                }
                if (meta.has("version")) {
                    version = meta.get("version").getAsString();
                }
                if (meta.has("pythonVersion")) {
                    pythonVersion = meta.get("pythonVersion").getAsString();
                }
            } catch (Exception e) {
                logger.warn("Bad meta for {}, using defaults: {}", pyFile.getFileName(), e.getMessage());
            }
        }

        return new SavedScript(sanitizeName(name), name, code, description, author,
                createdDate, fileTime(pyFile), folderPath, version, pythonVersion);
    }

    private String fileTime(Path p) {
        try {
            return Files.getLastModifiedTime(p).toInstant().toString();
        } catch (IOException e) {
            return Instant.now().toString();
        }
    }

    /**
     * One-time migration of the legacy {@code index.json} blob to per-file storage. The old index is moved to its archive name
     * first, and the scripts are written from the copy read. Each entry is read on its own: one that cannot be read or
     * migrated (empty, of the wrong type, in a linked folder, with the same name and folder as one migrated in this run, or a
     * write that fails) is recorded as it was in {@code index.json.refused-<time>}, and the {@code .py} this run created for it
     * is removed. An existing {@code .py} is never overwritten, except one this migration left cut short (no sidecar, and its
     * code the start of the entry's): that one is finished, through a temporary file moved into place (only its sidecar is
     * written when its code is already whole). A {@code .py} there in another case is refused, as a save refuses one. No
     * single entry stops the migration or the repository's start.
     */
    private void migrateLegacyIndexIfPresent() {
        if (!Files.exists(legacyIndexFile)) {
            return;
        }
        JsonElement parsed;
        Path archived = scriptsDirectory.resolve("index.json.migrated-" + System.currentTimeMillis());
        try {
            parsed = JsonParser.parseString(Files.readString(legacyIndexFile));
            // Archived before anything is written, and migrated from the copy read: if the move fails, nothing is written and
            // index.json is left, so the next start tries again with nothing to bring back. Migrating first and archiving
            // after left the scripts written and index.json in place when the move failed (a backup, sync or antivirus
            // program holding it open), and every later start brought back each script deleted since.
            saveStep("archive " + archived.getFileName());
            Files.move(legacyIndexFile, archived);
        } catch (Exception e) {
            logger.error("Legacy index migration failed before anything was migrated (leaving index.json in place)", e);
            return;
        }
        int migrated = 0;
        JsonObject refused = new JsonObject();
        Map<String, String> migratedHere = new HashMap<>();   // index key -> entry key, for the entries migrated in this run
        if (parsed.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : parsed.getAsJsonObject().entrySet()) {
                Path pyFile = null;
                boolean createdPy = false;
                try {
                    SavedScript s = entry.getValue().isJsonNull() ? null : GSON.fromJson(entry.getValue(), SavedScript.class);
                    if (s == null || s.getName() == null) {
                        throw new IllegalArgumentException(s == null ? "the entry is empty" : "the entry has no name");
                    }
                    String folder = ScriptFiles.spellingOnDisk(scriptsDirectory, normalizeFolder(s.getFolderPath()));
                    String there = migratedHere.get(key(folder, s.getName()));
                    if (there != null) {
                        // names are not case-sensitive within a folder: a second one would be hidden, or skipped
                        throw new IllegalArgumentException("the same name and folder as entry '" + there + "', already there");
                    }
                    Path dir = resolveFolder(folder);
                    // as a save does: never through a linked folder, nor by making the root itself again
                    requireNoLinkedFolder(dir);
                    createBelowRoot(dir);
                    requireInsideTree(dir);
                    pyFile = dir.resolve(fileBase(s.getName()) + PY_EXT);
                    Path metaFile = dir.resolve(fileBase(s.getName()) + META_EXT);
                    String code = s.getCode() == null ? "" : s.getCode();
                    // names are not case-sensitive within a folder: a .py there in any case is this entry's place
                    Path existing = ScriptFiles.namedIgnoringCase(dir, pyFile.getFileName().toString());
                    if (existing != null && !existing.getFileName().toString().equals(pyFile.getFileName().toString())) {
                        throw new IllegalArgumentException("'" + existing.getFileName() + "' is already in that folder, and"
                            + " names are not case-sensitive within a folder");
                    }
                    if (existing != null) {
                        // taken, so a later entry differing only by case is refused, not written beside it
                        migratedHere.put(key(folder, s.getName()), entry.getKey());
                        // a .py with no sidecar whose code is the start of this entry's is this migration's own, cut short
                        // (a start killed part-way, then the recovery in KNOWN_ISSUES): finish it. Anything else stays.
                        String was = Files.exists(metaFile) ? null : Files.readString(pyFile);
                        if (was == null || !code.startsWith(was)) {
                            continue;  // already migrated / newer file present
                        }
                        if (!was.equals(code)) {
                            // into a temporary file, then moved into place: a write that fails leaves the .py as it was
                            Path tmp = pyFile.resolveSibling(pyFile.getFileName() + ".migrating-" + System.nanoTime());
                            try {
                                ScriptFiles.write(tmp, code, () -> saveStep("writing " + tmp.getFileName()),
                                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                                Files.move(tmp, pyFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                            } finally {
                                Files.deleteIfExists(tmp);
                            }
                        }
                    } else {
                        Files.createFile(pyFile);
                        createdPy = true;   // set before the write: a write that fails part-way leaves this run's own file
                        saveStep("migrate " + pyFile.getFileName());
                        Path py = pyFile;
                        ScriptFiles.write(py, code, () -> saveStep("writing " + py.getFileName()),
                            StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                    }
                    JsonObject meta = new JsonObject();
                    meta.addProperty("name", s.getName());
                    meta.addProperty("description", s.getDescription() == null ? "" : s.getDescription());
                    meta.addProperty("author", s.getAuthor() == null ? "Unknown" : s.getAuthor());
                    meta.addProperty("createdDate", s.getCreatedDate() == null
                            ? Instant.now().toString() : s.getCreatedDate());
                    meta.addProperty("version", s.getVersion() == null ? "1.0" : s.getVersion());
                    Files.writeString(metaFile, GSON.toJson(meta),
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                    migratedHere.put(key(folder, s.getName()), entry.getKey());
                    migrated++;
                } catch (IOException | RuntimeException e) {
                    // by its key: the entry itself may be empty or not an entry at all
                    logger.warn("Not migrating entry '{}' from the legacy index.json: {}", entry.getKey(), e.toString());
                    refused.add(entry.getKey(), entry.getValue());
                    if (createdPy) {
                        try {
                            Files.deleteIfExists(pyFile);   // a refused entry leaves nothing behind (a .py alone would be listed)
                        } catch (IOException e2) {
                            logger.warn("Could not remove {}, written for the refused entry '{}': {}", pyFile, entry.getKey(),
                                e2.toString());
                        }
                    }
                }
            }
        } else if (!parsed.isJsonNull()) {
            logger.warn("The legacy index.json holds no entries (not a JSON object); nothing migrated, kept in {}", archived);
        }
        logger.info("Migrated {} script(s) from legacy index.json to per-file storage; old index kept at {}",
                migrated, archived.getFileName());
        if (refused.size() > 0) {
            // kept aside, apart from the archive, which holds every entry: index.json itself is already gone, so no later
            // start migrates again
            Path aside = archived.resolveSibling(archived.getFileName().toString().replace(".migrated-", ".refused-"));
            boolean created = false;
            try {
                Files.createFile(aside);
                created = true;
                saveStep("refused " + aside.getFileName());
                // nulls kept: an empty entry is recorded as one, not dropped
                Files.writeString(aside, new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(refused),
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                logger.warn("{} script(s) from the legacy index.json were not migrated; they are kept in {}", refused.size(),
                    aside);
            } catch (IOException | RuntimeException e) {
                if (created) {
                    try {
                        Files.deleteIfExists(aside);   // not an empty or part-written list where the log points
                    } catch (IOException e2) {
                        logger.debug("Could not remove {}: {}", aside, e2.toString());
                    }
                }
                logger.warn("{} script(s) from the legacy index.json were not migrated; they are in {} (could not write {}: {})",
                    refused.size(), archived, aside, e.toString());
            }
        }
    }

    // ========================================================================
    // Filesystem watcher
    // ========================================================================

    private void startWatcher() {
        try {
            watchService = scriptsPath.getFileSystem().newWatchService();
            synchronized (this) {
                // a scripts folder removed and made again is a new folder: nothing inside the tree reports its creation
                watchParents();
                registerAll(scriptsDirectory);
            }
            watching = true;
            watcherThread = new Thread(this::watchLoop, "python3-scripts-watcher");
            watcherThread.setDaemon(true);
            watcherThread.start();
        } catch (IOException e) {
            logger.warn("Could not start script filesystem watcher (edits will need a module reload): {}",
                    e.getMessage());
        }
    }

    /**
     * Watches every folder under {@code root}. A folder below the root that cannot be read (or registered) is warned about and
     * skipped, as the scan skips it, and the rest of the tree is still watched: rethrowing stopped the watcher from starting at
     * all with one such folder in the tree, and stopped a rescan's re-register part-way, leaving the folders after it unwatched.
     * Only a root that cannot be read fails.
     */
    private void registerAll(Path root) throws IOException {
        walk(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                try {
                    WatchKey k = dir.register(watchService,
                            StandardWatchEventKinds.ENTRY_CREATE,
                            StandardWatchEventKinds.ENTRY_MODIFY,
                            StandardWatchEventKinds.ENTRY_DELETE);
                    Object fileKey = attrs.fileKey();
                    folderKeys.put(k, fileKey == null ? NO_FILE_KEY : fileKey);
                } catch (NoSuchFileException e) {
                    return FileVisitResult.SKIP_SUBTREE;   // removed since it was listed; the folders after it still get watched
                } catch (IOException e) {
                    if (dir.equals(root)) {
                        throw e;
                    }
                    logger.warn("Not watching folder {}: {}", dir, e.toString());   // its subfolders are still tried
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException {
                if (e instanceof NoSuchFileException) {
                    return FileVisitResult.CONTINUE;
                }
                if (file.equals(root)) {
                    throw e;
                }
                logger.warn("Not watching unreadable {}: {}", file, e.toString());
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                if (e != null && !(e instanceof NoSuchFileException)) {
                    if (dir.equals(root)) {
                        throw e;
                    }
                    logger.warn("Not watching the rest of unreadable folder {}: {}", dir, e.toString());
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * Watches the configured scripts path's parent for that one entry: a scripts folder removed and made again, or a link
     * replaced or made there, is reported here (at its nearest existing folder while the parent does not exist). Anything
     * further along a link (its target, or a folder or link on the way to it, removed, made or re-pointed) is caught by the
     * watcher's tick, which compares the real path (see {@link #watchLoop}): one check for every shape of link chain, not a
     * watch per shape. A key no longer needed is cancelled, unless a folder of the tree shares it. Under the lock.
     */
    private synchronized void watchParents() throws IOException {
        Map<Path, Set<Path>> want = new LinkedHashMap<>();
        wantParentOf(want, scriptsPath);
        Map<WatchKey, Set<Path>> keys = new HashMap<>();
        for (Map.Entry<Path, Set<Path>> e : want.entrySet()) {
            try {
                // the same kinds as a folder of the tree: registering a folder again replaces its kinds, and the two may share
                WatchKey k = e.getKey().register(watchService, StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE);
                keys.computeIfAbsent(k, x -> new HashSet<>()).addAll(e.getValue());
            } catch (NoSuchFileException e2) {
                // removed since it was checked: the next pass watches what is there then
            } catch (IOException e2) {
                if (e.getKey().equals(scriptsPath.getParent())) {
                    throw e2;
                }
                logger.warn("Not watching folder {} for the scripts folder's link: {}", e.getKey(), e2.toString());
            }
        }
        for (WatchKey old : parentKeys.keySet()) {
            if (!keys.containsKey(old) && !folderKeys.containsKey(old)) {
                old.cancel();
            }
        }
        parentKeys = keys;
    }

    /** Adds {@code p}'s parent, or its nearest existing ancestor, with the entry there that leads to {@code p}. */
    private static void wantParentOf(Map<Path, Set<Path>> want, Path p) {
        Path child = p;
        Path parent = p.getParent();
        while (parent != null && !Files.isDirectory(parent)) {
            child = parent;
            parent = parent.getParent();
        }
        if (parent != null && child.getFileName() != null) {
            want.computeIfAbsent(parent, x -> new HashSet<>()).add(child.getFileName());
        }
    }

    /**
     * Cancels every key that no longer watches a folder of the tree. The JDK key follows the folder, not its path: a folder
     * moved out of the tree, or the scripts folder moved away, kept its watch, its changes rescanned the real tree for nothing,
     * and its watches counted against the user's inotify limit until it was deleted. Its {@code watchable()} still names the
     * old path, so a key is kept only while that path is under the scripts folder and is still the folder it was registered
     * for. A folder renamed inside the tree loses its stale key here too, and the re-register that follows gives it one that
     * names its real path.
     */
    private void cancelKeysOutsideTheTree() {
        for (Iterator<Map.Entry<WatchKey, Object>> it = folderKeys.entrySet().iterator(); it.hasNext();) {
            Map.Entry<WatchKey, Object> e = it.next();
            WatchKey k = e.getKey();
            if (!k.isValid()) {
                it.remove();   // its folder was deleted
            } else if (!stillWatches((Path) k.watchable(), e.getValue())) {
                if (!parentKeys.containsKey(k)) {
                    k.cancel();   // a folder that is also the watched parent keeps its key
                }
                it.remove();
            }
        }
    }

    private boolean stillWatches(Path folder, Object fileKey) {
        if (!folder.startsWith(scriptsDirectory)) {
            return false;
        }
        try {
            BasicFileAttributes now = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return now.isDirectory() && (fileKey == NO_FILE_KEY || fileKey.equals(now.fileKey()));
        } catch (NoSuchFileException e) {
            return false;
        } catch (IOException e) {
            return true;   // cannot tell: keep it
        }
    }

    private void watchLoop() {
        long period = TimeUnit.SECONDS.toNanos(ROOT_CHECK_SECONDS);
        long nextCheck = System.nanoTime() + period;
        while (watching) {
            WatchKey key;
            try {
                key = watchService.poll(Math.max(0, nextCheck - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (InterruptedException | ClosedWatchServiceException e) {
                return;
            }
            try {
                if (key != null && !handle(key)) {
                    return;
                }
                // The tick, on a deadline from the last one, not only when no event came for its period: steady events
                // beside the scripts folder (default-python.txt written in its parent) would otherwise put it off for good.
                // A change no watch reports (a folder above the watched parent removed and made again, a link in the middle
                // of the target's path re-pointed, a target folder swapped in by two renames or removed and made again)
                // still changes the real path or the folder's file key. Compared, not rescanned: an idle tick costs one
                // toRealPath and one stat.
                if (System.nanoTime() - nextCheck >= 0) {
                    nextCheck = System.nanoTime() + period;
                    if (rootMoved()) {
                        runDebounceHook();
                        rescan();
                    }
                }
            } catch (ClosedWatchServiceException e) {
                // close() landed during the pass: a key's cancel, a folder's register or the drain met the closed service.
                // That is the module shutting down, not a failed pass: no warning, and the thread ends.
                logger.debug("Script watch service closed during a pass, watcher stopping");
                return;
            } catch (RuntimeException e) {
                // One bad pass must not end the thread: nothing outside the module would be noticed again until a restart.
                logger.warn("Script watcher pass failed, still watching", e);
            }
        }
    }

    /** One batch of events: any change in the tree, or an overflow, rescans it. False when interrupted. */
    private boolean handle(WatchKey key) {
        boolean relevant = false;
        try {
            for (WatchEvent<?> event : key.pollEvents()) {
                Runnable hook = eventHook;
                if (hook != null) {
                    eventHook = null;
                    hook.run();
                }
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                    relevant = true;   // events were lost: only a rescan can say what changed
                    continue;
                }
                if (!(event.context() instanceof Path)) {
                    continue;
                }
                Set<Path> names = parentKeys.get(key);
                if (names != null && !folderKeys.containsKey(key) && !names.contains((Path) event.context())) {
                    continue;   // something else beside the scripts folder, or beside a link or target along it
                }
                // not only a script or its meta: a folder moved out of the tree reports one ENTRY_DELETE, for the folder,
                // and nothing for the scripts in it
                relevant = true;
            }
        } finally {
            // a key left unreset is never signalled again: its folder would go unwatched for good
            if (!key.reset() && key.watchable().equals(scriptsDirectory)) {
                // The root folder itself was removed: its key is signalled invalid with no event. Made again at once, it
                // has the same real path and often the same inode (the tick cannot tell), so only this pass watches it.
                relevant = true;
            }
        }

        if (relevant) {
            // Debounce: editors often fire several events per save.
            runDebounceHook();
            try {
                TimeUnit.MILLISECONDS.sleep(250);
            } catch (InterruptedException e) {
                return false;
            }
            // Drain any events that arrived during the debounce window.
            WatchKey extra;
            while ((extra = watchService.poll()) != null) {
                extra.pollEvents();
                extra.reset();
            }
            // Register every folder again, after the drain and before the scan, so none is left unwatched (a later change in
            // it would otherwise never be noticed): this is what picks up a new folder. It does not ask whether the event was
            // for a folder: a folder renamed in the tree keeps its old WatchKey, whose watchable() still names the old path,
            // so an event in it cannot be resolved to a real path, and the drain can swallow a folder's create event.
            // Registering a folder already watched is harmless.
            rescan();
        }
        return true;
    }

    private void runDebounceHook() {
        Runnable hook = debounceHook;
        if (hook != null) {
            debounceHook = null;
            hook.run();
        }
    }

    /** Under the lock, as a save's or delete's own refresh is: the root, the keys and the index change together. */
    private synchronized void rescan() {
        refreshScriptsDirectory();
        rewatch();
        int before = scriptIndex.size();
        reloadFromDisk();
        logger.info("Reloaded scripts from disk after change ({} -> {})", before, scriptIndex.size());
    }

    // ========================================================================
    // Path helpers
    // ========================================================================

    /** Normalises a folder path: strips slashes, rejects traversal. */
    private String normalizeFolder(String folderPath) {
        if (folderPath == null) {
            return "";
        }
        String f = folderPath.replace('\\', '/').replaceAll("^/+|/+$", "").trim();
        if (f.contains("..")) {
            throw new IllegalArgumentException("Invalid folder path: " + folderPath);
        }
        return f;
    }

    /** Resolves a folder path to an absolute directory inside the scripts root. */
    private Path resolveFolder(String folderPath) {
        String f = normalizeFolder(folderPath);
        Path dir = f.isEmpty() ? scriptsDirectory : scriptsDirectory.resolve(f);
        Path normalized = dir.normalize();
        if (!normalized.startsWith(scriptsDirectory)) {
            throw new IllegalArgumentException("Folder escapes scripts directory: " + folderPath);
        }
        return normalized;
    }

    /** Filesystem-safe base name (keeps case/spaces; replaces illegal chars). */
    private String fileBase(String name) {
        return name.trim().replaceAll("[^a-zA-Z0-9 _.\\-]", "_");
    }

    private String sanitizeName(String name) {
        if (name == null) {
            return "unnamed";
        }
        return name.trim().toLowerCase()
                .replaceAll("[^a-z0-9_-]", "_")
                .replaceAll("_+", "_");
    }

    // ========================================================================
    // Data classes (unchanged)
    // ========================================================================

    public static class SavedScript {
        private final String id;
        private final String name;
        private final String code;
        private final String description;
        private final String author;
        private final String createdDate;
        private final String lastModified;
        private final String folderPath;
        private final String version;
        private final String pythonVersion;

        public SavedScript(String id, String name, String code, String description,
                           String author, String createdDate, String lastModified,
                           String folderPath, String version) {
            this(id, name, code, description, author, createdDate, lastModified, folderPath, version, null);
        }

        public SavedScript(String id, String name, String code, String description,
                           String author, String createdDate, String lastModified,
                           String folderPath, String version, String pythonVersion) {
            this.pythonVersion = pythonVersion;
            this.id = id;
            this.name = name;
            this.code = code;
            this.description = description;
            this.author = author;
            this.createdDate = createdDate;
            this.lastModified = lastModified;
            this.folderPath = folderPath;
            this.version = version;
        }

        /** The Python this script runs on by default (e.g. "3.12"), or null for the gateway default. */
        public String getPythonVersion() {
            return pythonVersion;
        }
        public String getId() {
            return id;
        }
        public String getName() {
            return name;
        }
        public String getCode() {
            return code;
        }
        public String getDescription() {
            return description;
        }
        public String getAuthor() {
            return author;
        }
        public String getCreatedDate() {
            return createdDate;
        }
        public String getLastModified() {
            return lastModified;
        }
        public String getFolderPath() {
            return folderPath;
        }
        public String getVersion() {
            return version;
        }    }

    public static class ScriptMetadata {
        private final String id;
        private final String name;
        private final String description;
        private final String author;
        private final String createdDate;
        private final String lastModified;
        private final String folderPath;
        private final String version;
        private String pythonVersion;

        public String getPythonVersion() {
            return pythonVersion;
        }

        public ScriptMetadata withPythonVersion(String v) {
            this.pythonVersion = v;
            return this;
        }

        public ScriptMetadata(String id, String name, String description,
                              String author, String createdDate, String lastModified,
                              String folderPath, String version) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.author = author;
            this.createdDate = createdDate;
            this.lastModified = lastModified;
            this.folderPath = folderPath;
            this.version = version;
        }

        public String getId() {
            return id;
        }
        public String getName() {
            return name;
        }
        public String getDescription() {
            return description;
        }
        public String getAuthor() {
            return author;
        }
        public String getCreatedDate() {
            return createdDate;
        }
        public String getLastModified() {
            return lastModified;
        }
        public String getFolderPath() {
            return folderPath;
        }
        public String getVersion() {
            return version;
        }
    }
}
