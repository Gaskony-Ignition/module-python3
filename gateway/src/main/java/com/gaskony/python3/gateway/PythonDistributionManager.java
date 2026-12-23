package com.gaskony.python3.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

/**
 * Manages embedded Python distributions.
 * Supports downloading, installing, and uninstalling multiple Python versions.
 *
 * <p>Each Python version is installed into its own subdirectory under the distributions
 * directory (e.g., {@code python3-integration/distributions/3.11/}).</p>
 *
 * <p>Available versions for download are sourced from the
 * <a href="https://github.com/astral-sh/python-build-standalone">python-build-standalone</a> project.</p>
 *
 * @since v3.1.0 - Multi-version support
 */
public class PythonDistributionManager {

    private static final Logger logger = LoggerFactory.getLogger(PythonDistributionManager.class);

    /**
     * Describes a downloadable Python version with URLs per platform.
     */
    public static class PythonDistribution {
        public final String version;         // e.g., "3.11"
        public final String fullVersion;     // e.g., "3.11.6"
        public final String releaseTag;      // e.g., "20231002"
        public final Map<String, String> platformUrls;  // os -> download URL

        public PythonDistribution(String version, String fullVersion, String releaseTag, Map<String, String> urls) {
            this.version = version;
            this.fullVersion = fullVersion;
            this.releaseTag = releaseTag;
            this.platformUrls = Collections.unmodifiableMap(urls);
        }
    }

    /**
     * Status information for an installed (or available) Python version.
     */
    public static class VersionStatus {
        public final String version;
        public final String fullVersion;
        public final boolean installed;
        public final boolean available;   // available for download
        public final String pythonPath;   // executable path if installed
        public final long installSizeBytes;

        public VersionStatus(String version, String fullVersion, boolean installed,
                             boolean available, String pythonPath, long installSizeBytes) {
            this.version = version;
            this.fullVersion = fullVersion;
            this.installed = installed;
            this.available = available;
            this.pythonPath = pythonPath;
            this.installSizeBytes = installSizeBytes;
        }
    }

    // python-build-standalone release the pins below were taken from. Looked up on 23/12/2026 from
    // https://raw.githubusercontent.com/astral-sh/python-build-standalone/latest-release/latest-release.json
    // (tag 20261215); the project moved from indygreg/ to astral-sh/, the old name still redirects.
    // Versions: the CPython lines still supported on 23/12/2026 (3.11 to 2027-10, 3.12 to 2028-10,
    // 3.13 to 2029-10, 3.14 to 2030-10, per endoflife.date). 3.9 and 3.10 are end-of-life and dropped.
    // 3.15 shipped in October 2026 but its package wheels lag, so it is not offered yet.
    static final String RELEASE_TAG = "20261215";
    static final String RELEASE_BASE = "https://github.com/astral-sh/python-build-standalone/releases/download/" + RELEASE_TAG + "/";

    // Available Python distributions (from python-build-standalone)
    static final Map<String, PythonDistribution> AVAILABLE_DISTRIBUTIONS = new LinkedHashMap<>();  // package-private for pin-coverage test
    static {
        Map<String, String> py311 = new HashMap<>();
        py311.put("windows", RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-pc-windows-msvc-install_only.tar.gz");
        py311.put("linux", RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz");
        py311.put("linux-arm64", RELEASE_BASE + "cpython-3.11.18+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz");
        py311.put("macos-x64", RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-apple-darwin-install_only.tar.gz");
        py311.put("macos-arm64", RELEASE_BASE + "cpython-3.11.18+20261215-aarch64-apple-darwin-install_only.tar.gz");
        AVAILABLE_DISTRIBUTIONS.put("3.11", new PythonDistribution("3.11", "3.11.18", RELEASE_TAG, py311));

        Map<String, String> py312 = new HashMap<>();
        py312.put("windows", RELEASE_BASE + "cpython-3.12.16+20261215-x86_64-pc-windows-msvc-install_only.tar.gz");
        py312.put("linux", RELEASE_BASE + "cpython-3.12.16+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz");
        py312.put("linux-arm64", RELEASE_BASE + "cpython-3.12.16+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz");
        py312.put("macos-x64", RELEASE_BASE + "cpython-3.12.16+20261215-x86_64-apple-darwin-install_only.tar.gz");
        py312.put("macos-arm64", RELEASE_BASE + "cpython-3.12.16+20261215-aarch64-apple-darwin-install_only.tar.gz");
        AVAILABLE_DISTRIBUTIONS.put("3.12", new PythonDistribution("3.12", "3.12.16", RELEASE_TAG, py312));

        Map<String, String> py313 = new HashMap<>();
        py313.put("windows", RELEASE_BASE + "cpython-3.13.18+20261215-x86_64-pc-windows-msvc-install_only.tar.gz");
        py313.put("linux", RELEASE_BASE + "cpython-3.13.18+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz");
        py313.put("linux-arm64", RELEASE_BASE + "cpython-3.13.18+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz");
        py313.put("macos-x64", RELEASE_BASE + "cpython-3.13.18+20261215-x86_64-apple-darwin-install_only.tar.gz");
        py313.put("macos-arm64", RELEASE_BASE + "cpython-3.13.18+20261215-aarch64-apple-darwin-install_only.tar.gz");
        AVAILABLE_DISTRIBUTIONS.put("3.13", new PythonDistribution("3.13", "3.13.18", RELEASE_TAG, py313));

        Map<String, String> py314 = new HashMap<>();
        py314.put("windows", RELEASE_BASE + "cpython-3.14.11+20261215-x86_64-pc-windows-msvc-install_only.tar.gz");
        py314.put("linux", RELEASE_BASE + "cpython-3.14.11+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz");
        py314.put("linux-arm64", RELEASE_BASE + "cpython-3.14.11+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz");
        py314.put("macos-x64", RELEASE_BASE + "cpython-3.14.11+20261215-x86_64-apple-darwin-install_only.tar.gz");
        py314.put("macos-arm64", RELEASE_BASE + "cpython-3.14.11+20261215-aarch64-apple-darwin-install_only.tar.gz");
        AVAILABLE_DISTRIBUTIONS.put("3.14", new PythonDistribution("3.14", "3.14.11", RELEASE_TAG, py314));
    }

    // Legacy single-version URLs (the embedded default, Python 3.11)
    static final Map<String, String> DISTRIBUTION_URLS = new HashMap<>();  // package-private for pin-coverage test
    static {
        DISTRIBUTION_URLS.put("windows", RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-pc-windows-msvc-install_only.tar.gz");
        DISTRIBUTION_URLS.put("linux", RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz");
        DISTRIBUTION_URLS.put("linux-arm64", RELEASE_BASE + "cpython-3.11.18+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz");
        DISTRIBUTION_URLS.put("macos-x64", RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-apple-darwin-install_only.tar.gz");
        DISTRIBUTION_URLS.put("macos-arm64", RELEASE_BASE + "cpython-3.11.18+20261215-aarch64-apple-darwin-install_only.tar.gz");
    }

    private final Path moduleDataDir;
    private final Path pythonDir;           // Legacy single-version dir
    private final Path distributionsDir;    // Multi-version distributions dir
    private String pythonExecutable;
    private final boolean autoDownload;

    // Track installed versions
    private final Map<String, String> installedVersionPaths = new ConcurrentHashMap<>();

    // Installation progress callback
    private volatile InstallProgressListener progressListener;

    /**
     * Listener for installation progress updates.
     */
    public interface InstallProgressListener {
        void onProgress(String version, String stage, int percentComplete, String message);
        void onComplete(String version, boolean success, String message);
    }

    /**
     * Create a Python distribution manager
     *
     * @param moduleDataDir Directory for module data
     * @param autoDownload  Whether to auto-download Python if not found
     */
    public PythonDistributionManager(Path moduleDataDir, boolean autoDownload) {
        this.moduleDataDir = moduleDataDir;
        this.pythonDir = moduleDataDir.resolve("python");
        this.distributionsDir = moduleDataDir.resolve("distributions");
        this.autoDownload = autoDownload;

        try {
            Files.createDirectories(moduleDataDir);
            Files.createDirectories(pythonDir);
            Files.createDirectories(distributionsDir);
        } catch (IOException e) {
            logger.error("Failed to create module directories", e);
        }

        // Scan for already-installed distributions
        scanInstalledDistributions();
    }

    /**
     * Set a progress listener for installation updates.
     */
    public void setProgressListener(InstallProgressListener listener) {
        this.progressListener = listener;
    }

    // ========================================================================
    // Multi-version API (v3.1.0)
    // ========================================================================

    /**
     * Get all available Python versions with their install status.
     *
     * @return list of version status objects
     */
    public List<VersionStatus> getAllVersionStatuses() {
        List<VersionStatus> statuses = new ArrayList<>();
        String os = detectOS();

        for (Map.Entry<String, PythonDistribution> entry : AVAILABLE_DISTRIBUTIONS.entrySet()) {
            String version = entry.getKey();
            PythonDistribution dist = entry.getValue();

            boolean available = dist.platformUrls.containsKey(os);
            boolean installed = isVersionInstalled(version);
            String execPath = installed ? getVersionExecutablePath(version) : null;
            long size = installed ? getInstalledSize(version) : 0;

            statuses.add(new VersionStatus(version, dist.fullVersion,
                    installed, available, execPath, size));
        }

        return statuses;
    }

    /**
     * Get the list of available Python versions (that can be downloaded).
     *
     * @return sorted list of version strings
     */
    public List<String> getAvailableDownloadVersions() {
        String os = detectOS();
        List<String> versions = new ArrayList<>();

        for (Map.Entry<String, PythonDistribution> entry : AVAILABLE_DISTRIBUTIONS.entrySet()) {
            if (entry.getValue().platformUrls.containsKey(os)) {
                versions.add(entry.getKey());
            }
        }

        Collections.sort(versions);
        return versions;
    }

    /**
     * Get the list of currently installed Python versions.
     *
     * @return sorted list of installed version strings
     */
    public List<String> getInstalledVersions() {
        List<String> versions = new ArrayList<>(installedVersionPaths.keySet());
        Collections.sort(versions);
        return versions;
    }

    /**
     * Check if a specific version is installed.
     *
     * @param version the Python version (e.g., "3.11")
     * @return true if installed
     */
    public boolean isVersionInstalled(String version) {
        return installedVersionPaths.containsKey(version);
    }

    /**
     * Get the Python executable path for a specific installed version.
     *
     * @param version the Python version (e.g., "3.11")
     * @return path to executable, or null if not installed
     */
    public String getVersionExecutablePath(String version) {
        return installedVersionPaths.get(version);
    }

    /**
     * Install a specific Python version by downloading from python-build-standalone.
     *
     * @param version the Python version to install (e.g., "3.11")
     * @throws IOException if download or extraction fails
     * @throws IllegalArgumentException if version is not available
     */
    public void installVersion(String version) throws IOException {
        PythonDistribution dist = AVAILABLE_DISTRIBUTIONS.get(version);
        if (dist == null) {
            throw new IllegalArgumentException("Unknown Python version: " + version
                    + ". Available: " + AVAILABLE_DISTRIBUTIONS.keySet());
        }

        String os = detectOS();
        String url = dist.platformUrls.get(os);
        if (url == null) {
            throw new IOException("No Python " + version + " distribution available for OS: " + os);
        }

        if (isVersionInstalled(version)) {
            logger.info("Python {} is already installed", version);
            return;
        }

        Path versionDir = distributionsDir.resolve(version);
        Files.createDirectories(versionDir);

        logger.info("Installing Python {} ({}) for {}", version, dist.fullVersion, os);
        notifyProgress(version, "downloading", 0, "Starting download...");

        Path downloadPath = Files.createTempFile("python-" + version + "-", ".tar.gz");

        try {
            downloadFileWithProgress(url, downloadPath, version);
            notifyProgress(version, "verifying", 75, "Verifying integrity...");

            // Verify pinned SHA-256 before extraction. Refuses by default if no
            // hash is configured (override via -Dignition.python3.skipChecksum=true).
            verifyDownloadedTarball(downloadPath, url);

            notifyProgress(version, "extracting", 80, "Extracting...");

            extractTarGz(downloadPath, versionDir);
            notifyProgress(version, "verifying", 95, "Verifying installation...");

            // Find and verify the executable
            String execPath = findVersionExecutable(version, versionDir);
            if (execPath == null) {
                deleteDirectory(versionDir);
                throw new IOException("Python " + version + " extraction succeeded but executable not found");
            }

            // Validate the installation
            if (!isPythonValid(execPath)) {
                deleteDirectory(versionDir);
                throw new IOException("Python " + version + " executable is not valid: " + execPath);
            }

            installedVersionPaths.put(version, execPath);
            logger.info("Python {} installed successfully at: {}", version, execPath);
            notifyProgress(version, "complete", 100, "Installation complete");
            notifyComplete(version, true, "Python " + version + " installed successfully");

        } catch (IOException e) {
            logger.error("Failed to install Python {}", version, e);
            notifyComplete(version, false, "Installation failed: " + e.getMessage());
            // Clean up partial installation
            try {
                deleteDirectory(versionDir);
            } catch (IOException cleanupErr) {
                logger.warn("Failed to clean up failed installation for {}", version);
            }
            throw e;
        } finally {
            try {
                Files.deleteIfExists(downloadPath);
            } catch (IOException e) {
                logger.warn("Failed to delete temp file: {}", downloadPath);
            }
        }
    }

    /**
     * Uninstall a specific Python version.
     *
     * @param version the Python version to uninstall
     * @throws IOException if deletion fails
     */
    public void uninstallVersion(String version) throws IOException {
        if (!isVersionInstalled(version)) {
            logger.info("Python {} is not installed, nothing to uninstall", version);
            return;
        }

        Path versionDir = distributionsDir.resolve(version);
        logger.info("Uninstalling Python {} from: {}", version, versionDir);

        deleteDirectory(versionDir);
        installedVersionPaths.remove(version);

        logger.info("Python {} uninstalled successfully", version);
    }

    /**
     * Get the full version string for a distribution (e.g., "3.11.6").
     *
     * @param version the short version (e.g., "3.11")
     * @return the full version string, or the short version if not found
     */
    public String getFullVersion(String version) {
        PythonDistribution dist = AVAILABLE_DISTRIBUTIONS.get(version);
        return dist != null ? dist.fullVersion : version;
    }

    /**
     * Get the installed size of a Python version in bytes.
     *
     * @param version the Python version
     * @return size in bytes, or 0 if not installed
     */
    public long getInstalledSize(String version) {
        Path versionDir = distributionsDir.resolve(version);
        if (!Files.exists(versionDir)) {
            return 0;
        }

        try {
            return Files.walk(versionDir)
                    .filter(Files::isRegularFile)
                    .mapToLong(p -> {
                        try {
                            return Files.size(p);
                        } catch (IOException e) {
                            return 0;
                        }
                    })
                    .sum();
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Scan for already-installed distributions on startup.
     */
    private void scanInstalledDistributions() {
        if (!Files.exists(distributionsDir)) {
            return;
        }

        try {
            Files.list(distributionsDir)
                    .filter(Files::isDirectory)
                    .forEach(versionDir -> {
                        String version = versionDir.getFileName().toString();
                        String execPath = findVersionExecutable(version, versionDir);
                        if (execPath != null && isPythonValid(execPath)) {
                            installedVersionPaths.put(version, execPath);
                            logger.info("Found installed Python {}: {}", version, execPath);
                        }
                    });
        } catch (IOException e) {
            logger.error("Failed to scan installed distributions", e);
        }

        logger.info("Installed Python distributions: {}", installedVersionPaths.keySet());
    }

    /**
     * Find the Python executable for a specific version in its install directory.
     */
    private String findVersionExecutable(String version, Path versionDir) {
        String os = detectOS();

        // python-build-standalone extracts to a "python" subdirectory
        Path pythonSubDir = versionDir.resolve("python");
        if (!Files.exists(pythonSubDir)) {
            // Some versions may extract directly
            pythonSubDir = versionDir;
        }

        Path executable;
        if ("windows".equals(os)) {
            executable = pythonSubDir.resolve("python.exe");
        } else {
            // Try version-specific binary first (e.g., python3.11)
            PythonDistribution dist = AVAILABLE_DISTRIBUTIONS.get(version);
            if (dist != null) {
                executable = pythonSubDir.resolve("bin/python" + dist.fullVersion.substring(0, dist.fullVersion.lastIndexOf('.')));
                if (!Files.exists(executable)) {
                    executable = pythonSubDir.resolve("bin/python3." + version.split("\\.")[1]);
                }
            } else {
                executable = pythonSubDir.resolve("bin/python3");
            }

            if (!Files.exists(executable)) {
                executable = pythonSubDir.resolve("bin/python3");
            }
            if (!Files.exists(executable)) {
                executable = pythonSubDir.resolve("bin/python");
            }
        }

        if (Files.exists(executable)) {
            try {
                executable.toFile().setExecutable(true);
            } catch (Exception e) {
                // Ignore on Windows
            }
            return executable.toString();
        }

        return null;
    }

    // ========================================================================
    // Legacy single-version API (backward compatibility)
    // ========================================================================

    /** Why an explicitly configured interpreter was refused, for the status view; null when none was. */
    private volatile String configuredPathProblem;
    /** Where the interpreter in use came from, in words for the status view. */
    private volatile String lastSource;

    /** An interpreter named by -Dignition.python3.venv / .path / IGNITION_PYTHON3_PATH that works, else null. */
    public String getExplicitPython() {
        return detectVirtualEnv();
    }

    private Path savedDefaultFile() {
        return moduleDataDir.resolve("default-python.txt");
    }

    /** The interpreter chosen at first start, if it is still there; the default stays it when others are installed. */
    public String readSavedDefault() {
        try {
            Path f = savedDefaultFile();
            if (Files.exists(f)) {
                String p = Files.readString(f).trim();
                if (!p.isEmpty() && isPythonValid(p)) {
                    lastSource = "the Python chosen when the module first started";
                    return p;
                }
            }
        } catch (IOException e) {
            logger.warn("Could not read the saved default Python: {}", e.getMessage());
        }
        return null;
    }

    /** Remember the default so installing another Python from the Versions page never replaces it. */
    public void saveDefault(String pythonPath) {
        try {
            Files.createDirectories(moduleDataDir);
            if (!Files.exists(savedDefaultFile())) {
                Files.writeString(savedDefaultFile(), pythonPath);
            }
        } catch (IOException e) {
            logger.warn("Could not save the default Python: {}", e.getMessage());
        }
    }

    public String getLastSource() {
        return lastSource;
    }

    public String getConfiguredPathProblem() {
        return configuredPathProblem;
    }

    public boolean isAutoDownloadEnabled() {
        return autoDownload;
    }

    /** A download failure in words a gateway administrator can act on. */
    static String explainDownloadFailure(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String m = root.getClass().getSimpleName() + (root.getMessage() != null ? ": " + root.getMessage() : "");
        if (root instanceof java.net.UnknownHostException || root instanceof java.net.ConnectException
                || root instanceof java.net.SocketTimeoutException || root instanceof java.net.NoRouteToHostException) {
            return "No Python 3 was found and this gateway could not download one (it cannot reach github.com: " + m + ").";
        }
        return "No Python 3 was found and downloading one failed: " + e.getMessage();
    }

    /**
     * Get Python executable path.
     * Priority for self-contained module:
     * 1. A configured interpreter or virtual environment (system property or environment variable)
     * 2. Embedded Python (if already installed)
     * 3. Download embedded Python (if autoDownload enabled)
     * 4. System Python (fallback if autoDownload disabled)
     *
     * @return Path to Python executable
     * @throws IOException if Python cannot be found or installed
     */
    public String getPythonPath() throws IOException {
        // Priority 1: Check for virtual environment via system property
        String venvPath = detectVirtualEnv();
        if (venvPath != null) {
            logger.info("Using virtual environment Python: {}", venvPath);
            return venvPath;
        }

        // Priority 2: Check if embedded Python already extracted (legacy path)
        if (isEmbeddedPythonInstalled()) {
            logger.info("Using embedded Python: {}", pythonExecutable);
            lastSource = "the Python this module downloaded earlier";
            return pythonExecutable;
        }

        // Priority 3: Check installed distributions (multi-version)
        if (!installedVersionPaths.isEmpty()) {
            // Prefer 3.11 if available, otherwise use the latest installed
            String preferred = installedVersionPaths.get("3.11");
            if (preferred != null) {
                logger.info("Using installed distribution Python 3.11: {}", preferred);
                lastSource = "a Python installed from the Versions page";
                return preferred;
            }
            // Use highest version
            List<String> versions = new ArrayList<>(installedVersionPaths.keySet());
            Collections.sort(versions);
            String latest = versions.get(versions.size() - 1);
            String latestPath = installedVersionPaths.get(latest);
            logger.info("Using installed distribution Python {}: {}", latest, latestPath);
            lastSource = "a Python installed from the Versions page";
            return latestPath;
        }

        // Priority 4: Download if enabled (prioritize self-contained distribution)
        if (autoDownload) {
            logger.info("Embedded Python not found, downloading distribution...");
            try {
                downloadAndInstall();
                lastSource = "a Python this module downloaded";
                return pythonExecutable;
            } catch (IOException e) {
                // An offline gateway that already has a system Python should simply use it.
                String fallback = detectSystemPython();
                if (fallback != null) {
                    logger.warn("Could not download Python ({}); using the system Python at {}", e.getMessage(), fallback);
                    lastSource = "the system Python (the download failed)";
                    return fallback;
                }
                throw new IOException(explainDownloadFailure(e), e);
            }
        }

        // Priority 5: Try system Python as fallback (only when autoDownload disabled)
        String systemPython = detectSystemPython();
        if (systemPython != null) {
            logger.info("Using system Python: {}", systemPython);
            lastSource = "the system Python";
            return systemPython;
        }

        throw new IOException(
                "Python 3 not found. Please install Python 3.8+ or enable auto-download.\n"
                        + "Set system property: -Dignition.python3.autodownload=true"
        );
    }

    /**
     * Detect virtual environment via system property.
     * Supports two configuration methods:
     * 1. Direct venv path: -Dignition.python3.venv=/path/to/venv
     * 2. Direct Python path pointing to venv: -Dignition.python3.path=/path/to/venv/bin/python3
     *
     * @return Path to Python executable in venv, or null if not configured
     */
    private String detectVirtualEnv() {
        // Method 1: Explicit venv directory
        String venvDir = System.getProperty("ignition.python3.venv");
        if (venvDir != null && !venvDir.isEmpty()) {
            String os = detectOS();
            Path venvPath;

            if ("windows".equals(os)) {
                venvPath = Path.of(venvDir, "Scripts", "python.exe");
            } else {
                venvPath = Path.of(venvDir, "bin", "python3");
            }

            if (Files.exists(venvPath) && Files.isExecutable(venvPath)) {
                String pythonPath = venvPath.toString();
                if (isPythonValid(pythonPath)) {
                    logger.info("Virtual environment detected: {}", venvDir);
                    lastSource = "the virtual environment in ignition.python3.venv";
                    return pythonPath;
                } else {
                    logger.warn("Virtual environment Python is invalid: {}", pythonPath);
                }
            } else {
                logger.warn("Virtual environment not found at: {}", venvPath);
            }
        }

        // Method 2: an explicit interpreter, -Dignition.python3.path or IGNITION_PYTHON3_PATH.
        // CLAUDE.md and the docs promise this wins over everything else; until 5.0.0 it was
        // honoured only when the file sat inside a venv, so a plain /usr/bin/python3 was ignored
        // and the module downloaded its own copy instead.
        String pythonPath = System.getProperty("ignition.python3.path");
        if (pythonPath == null || pythonPath.isEmpty()) {
            pythonPath = System.getenv("IGNITION_PYTHON3_PATH");
        }
        if (pythonPath != null && !pythonPath.isEmpty()) {
            if (isPythonValid(pythonPath)) {
                logger.info("Using the configured Python: {}", pythonPath);
                lastSource = "the configured path (ignition.python3.path)";
                return pythonPath;
            }
            configuredPathProblem = "The configured Python path '" + pythonPath
                    + "' does not run as Python 3.8 or newer.";
            logger.warn("{} Falling back to the other sources.", configuredPathProblem);
        }

        return null;
    }

    /**
     * Check if embedded Python is already installed (legacy single-version)
     */
    private boolean isEmbeddedPythonInstalled() {
        String os = detectOS();
        Path executable;

        if ("windows".equals(os)) {
            executable = pythonDir.resolve("python/python.exe");
        } else {
            // Try python3.11 first (standalone builds have broken python3 symlink)
            executable = pythonDir.resolve("python/bin/python3.11");
            if (!Files.exists(executable) || !Files.isExecutable(executable)) {
                // Fallback to python3
                executable = pythonDir.resolve("python/bin/python3");
            }
        }

        if (Files.exists(executable) && Files.isExecutable(executable)) {
            pythonExecutable = executable.toString();
            return true;
        }

        return false;
    }

    /**
     * Detect system Python installation
     */
    private String detectSystemPython() {
        String os = detectOS();
        String[] candidates;

        if ("windows".equals(os)) {
            candidates = new String[]{
                    "python3",
                    "python",
                    "C:\\Python311\\python.exe",
                    "C:\\Python310\\python.exe",
                    "C:\\Python39\\python.exe"
            };
        } else if (os.startsWith("macos")) {
            candidates = new String[]{
                    "python3",
                    "/usr/local/bin/python3",
                    "/opt/homebrew/bin/python3",
                    "/usr/bin/python3"
            };
        } else {
            candidates = new String[]{
                    "python3",
                    "/usr/bin/python3",
                    "/usr/local/bin/python3"
            };
        }

        for (String candidate : candidates) {
            if (isPythonValid(candidate)) {
                return candidate;
            }
        }

        return null;
    }

    /**
     * Test if a Python path is valid and version >= 3.8
     */
    boolean isPythonValid(String pythonPath) {
        try {
            ProcessBuilder pb = new ProcessBuilder(pythonPath, "--version");
            Process process = pb.start();

            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream())
            );
            String versionLine = reader.readLine();

            boolean exited = process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);

            if (exited && process.exitValue() == 0 && versionLine != null) {
                // Parse version (e.g., "Python 3.11.6")
                if (versionLine.startsWith("Python 3.")) {
                    String[] parts = versionLine.split(" ")[1].split("\\.");
                    int minor = Integer.parseInt(parts[1]);
                    if (minor >= 8) {
                        logger.debug("Valid Python found: {} ({})", pythonPath, versionLine);
                        return true;
                    }
                }
            }
        } catch (Exception e) {
            // Path not valid
        }

        return false;
    }

    /**
     * Download and install Python distribution (legacy single-version)
     */
    private void downloadAndInstall() throws IOException {
        String os = detectOS();
        String url = DISTRIBUTION_URLS.get(os);

        if (url == null) {
            throw new IOException("No Python distribution available for OS: " + os);
        }

        logger.info("Downloading Python distribution for {}", os);
        logger.info("URL: {}", url);

        // Download to temp file
        Path downloadPath = Files.createTempFile("python", ".tar.gz");

        try {
            downloadFile(url, downloadPath);
            logger.info("Download complete, verifying integrity...");

            // Verify pinned SHA-256 before extraction.
            verifyDownloadedTarball(downloadPath, url);

            logger.info("Integrity verified, extracting...");

            // Extract
            extractTarGz(downloadPath, pythonDir);

            logger.info("Python distribution installed successfully");

            // Verify installation
            if (!isEmbeddedPythonInstalled()) {
                throw new IOException("Python extraction succeeded but executable not found");
            }

        } finally {
            // Clean up download
            try {
                Files.deleteIfExists(downloadPath);
            } catch (IOException e) {
                logger.warn("Failed to delete temp file: {}", downloadPath);
            }
        }
    }

    /**
     * Download a file with progress logging
     */
    private void downloadFile(String urlString, Path destination) throws IOException {
        URL url = new URL(urlString);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(30000);

        long fileSize = conn.getContentLengthLong();
        logger.info("Download size: {} MB", fileSize / 1024 / 1024);

        try (InputStream in = new BufferedInputStream(conn.getInputStream());
             OutputStream out = new BufferedOutputStream(Files.newOutputStream(destination))) {

            byte[] buffer = new byte[8192];
            long totalRead = 0;
            int bytesRead;
            long lastLog = System.currentTimeMillis();

            while ((bytesRead = in.read(buffer)) != -1) {
                out.write(buffer, 0, bytesRead);
                totalRead += bytesRead;

                // Log progress every 5 seconds
                long now = System.currentTimeMillis();
                if (now - lastLog > 5000) {
                    double progress = (totalRead * 100.0) / fileSize;
                    logger.info("Download progress: {}/{} MB ({:.1f}%)",
                            totalRead / 1024 / 1024,
                            fileSize / 1024 / 1024,
                            progress);
                    lastLog = now;
                }
            }

            logger.info("Download complete: {} MB", totalRead / 1024 / 1024);
        }
    }

    /**
     * Download a file with progress callbacks (for multi-version installs).
     */
    private void downloadFileWithProgress(String urlString, Path destination, String version) throws IOException {
        URL url = new URL(urlString);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);

        // Handle redirects (GitHub releases use redirects)
        int responseCode = conn.getResponseCode();
        if (responseCode == HttpURLConnection.HTTP_MOVED_TEMP
                || responseCode == HttpURLConnection.HTTP_MOVED_PERM
                || responseCode == 307 || responseCode == 308) {
            String redirectUrl = conn.getHeaderField("Location");
            conn.disconnect();
            conn = (HttpURLConnection) new URL(redirectUrl).openConnection();
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(60000);
        }

        long fileSize = conn.getContentLengthLong();
        logger.info("Download size for Python {}: {} MB", version,
                fileSize > 0 ? fileSize / 1024 / 1024 : "unknown");

        try (InputStream in = new BufferedInputStream(conn.getInputStream());
             OutputStream out = new BufferedOutputStream(Files.newOutputStream(destination))) {

            byte[] buffer = new byte[8192];
            long totalRead = 0;
            int bytesRead;
            long lastNotify = System.currentTimeMillis();

            while ((bytesRead = in.read(buffer)) != -1) {
                out.write(buffer, 0, bytesRead);
                totalRead += bytesRead;

                long now = System.currentTimeMillis();
                if (now - lastNotify > 2000) {
                    int percent = fileSize > 0 ? (int) ((totalRead * 70) / fileSize) : -1;
                    String msg = fileSize > 0
                            ? String.format("Downloaded %d/%d MB", totalRead / 1024 / 1024, fileSize / 1024 / 1024)
                            : String.format("Downloaded %d MB", totalRead / 1024 / 1024);
                    notifyProgress(version, "downloading", Math.max(0, percent), msg);
                    logger.debug("Download progress for Python {}: {}", version, msg);
                    lastNotify = now;
                }
            }

            logger.info("Download complete for Python {}: {} MB", version, totalRead / 1024 / 1024);
        } finally {
            conn.disconnect();
        }
    }

    // ========================================================================
    // Tar extraction security limits
    // ========================================================================
    //
    // python-build-standalone tarballs are typically 30–60 MB compressed,
    // 100–250 MB uncompressed (the 3.13.0 linux tarball measures 131.8 MB
    // uncompressed). The 1024 MB total / 512 MB per-file caps below are loose
    // enough for legitimate CPython distributions but tight enough to refuse
    // a "zip-bomb-style" malicious tarball intended to fill the Gateway data
    // dir.
    //
    // Per-file was raised from 100 MB to 512 MB in v4.6.4: 3.13.0's
    // libpython3.13.so.1.0 is 108,772,936 bytes (103.7 MB) on its own, so the
    // old 100 MB cap rejected every 3.13 install outright. Total was raised
    // from 500 MB to 1024 MB in step, so it stays >= the per-file cap.
    //
    // The path-traversal guard (`assertWithinDestDir`) and the symlink/hardlink
    // refusal collectively close the original CVE-style "tar slip" attack
    // documented in `mod-python3.md` SEV-1 #4.

    /**
     * Maximum total uncompressed size of any tarball this manager will accept.
     *
     * <p>Volatile to allow package-private overrides during unit testing of
     * the size-cap branches without having to construct a 1024 MB+ fixture.
     * Production code never mutates this field.
     */
    static volatile long maxUncompressedTotalBytes = 1024L * 1024 * 1024; // 1024 MB

    /**
     * Maximum size of any single file inside a tarball.
     *
     * <p>512 MB clears 3.13's 103.7 MB {@code libpython3.13.so.1.0} (v4.6.4;
     * the old 100 MB cap rejected it) with headroom for future CPython
     * releases' shared libraries.
     *
     * <p>Volatile per {@link #maxUncompressedTotalBytes} — same rationale.
     */
    static volatile long maxPerFileBytes = 512L * 1024 * 1024; // 512 MB

    /** Maximum number of tar entries — refuses tarballs with absurd entry counts. */
    static volatile int maxEntryCount = 100_000;

    /**
     * Extract a tar.gz archive into {@code destDir} with full security validation.
     *
     * <p>Hardening:
     * <ol>
     *   <li><b>Tar-slip protection</b> — every entry's normalised path must remain inside
     *       {@code destDir}. Entries containing {@code ../}, absolute paths, or
     *       Windows-style drive letters are rejected.</li>
     *   <li><b>Contained links only</b> (v4.3.5) — symlink/hardlink entries are
     *       permitted only when the link target is relative and lexically resolves
     *       inside {@code destDir}; absolute or escaping targets are refused. CPython
     *       distributions require in-tree symlinks ({@code bin/python3 → python3.11}),
     *       so the previous blanket ban broke clean-gateway self-provisioning.</li>
     *   <li><b>Per-file size cap</b> — any entry whose declared size exceeds
     *       {@value #maxPerFileBytes} bytes is rejected before any bytes are written.</li>
     *   <li><b>Total size cap</b> — the running sum of uncompressed bytes is checked
     *       against {@value #maxUncompressedTotalBytes} after every write; if exceeded
     *       extraction is aborted (and partial files are left for the caller to clean up).</li>
     *   <li><b>Entry-count cap</b> — refuses tarballs declaring more than
     *       {@value #maxEntryCount} entries.</li>
     * </ol>
     *
     * @throws IOException with a {@code "Tar slip"}, {@code "Symbolic link"},
     *         {@code "Hard link"}, {@code "exceeds per-file"}, {@code "exceeds total"},
     *         or {@code "too many entries"} prefix on failure
     */
    void extractTarGz(Path tarGzPath, Path destDir) throws IOException {
        logger.info("Extracting to: {}", destDir);

        // Resolve destDir once so we can compare normalised paths cheaply per entry.
        Path normalisedDestDir = destDir.toAbsolutePath().normalize();
        Files.createDirectories(normalisedDestDir);

        long runningTotal = 0L;
        int extractedEntries = 0;

        try (InputStream fileIn = Files.newInputStream(tarGzPath);
             GZIPInputStream gzIn = new GZIPInputStream(fileIn);
             TarArchiveInputStream tarIn = new TarArchiveInputStream(gzIn)) {

            TarArchiveEntry entry;

            while ((entry = tarIn.getNextTarEntry()) != null) {
                extractedEntries++;
                if (extractedEntries > maxEntryCount) {
                    throw new IOException("Tarball declares too many entries (>" + maxEntryCount
                        + "); refusing extraction");
                }

                String entryName = entry.getName();

                // (1) Tar-slip guard — normalise then verify containment.
                Path resolved = normalisedDestDir.resolve(entryName).normalize().toAbsolutePath();
                if (!resolved.startsWith(normalisedDestDir)) {
                    throw new IOException("Tar slip: entry escapes destination directory: " + entryName);
                }
                // Also reject entries whose name is absolute (e.g. "/etc/passwd")
                if (entry.getName().startsWith("/") || entry.getName().startsWith("\\")) {
                    throw new IOException("Tar slip: absolute entry name: " + entryName);
                }

                // (2) Links. Real CPython distributions REQUIRE symlinks on
                // linux/macos (bin/python3 -> python3.11, lib aliases, ...), so a
                // blanket ban made every distribution un-extractable and a clean
                // gateway could never self-provision (workflow-1 defect, v4.3.5).
                // Policy now matches Python's own tarfile "data" filter: a link is
                // permitted ONLY if its target is relative and lexically resolves
                // inside destDir. Every link is checked individually, so chains
                // cannot escape either — the escaping hop is itself refused.
                if (entry.isSymbolicLink() || entry.isLink()) {
                    String linkKind = entry.isSymbolicLink() ? "Symbolic" : "Hard";
                    String linkName = entry.getLinkName();
                    if (linkName == null || linkName.isEmpty()
                            || linkName.startsWith("/") || linkName.startsWith("\\")
                            || linkName.contains(":")) {
                        throw new IOException(linkKind + " link with absolute or invalid target: "
                            + entryName + " -> " + linkName);
                    }
                    Path linkParent = resolved.getParent() != null ? resolved.getParent() : normalisedDestDir;
                    // Tar semantics: symlink targets are relative to the entry's
                    // directory; hardlink targets are relative to the archive root.
                    Path linkTarget = (entry.isSymbolicLink() ? linkParent : normalisedDestDir)
                            .resolve(linkName).normalize().toAbsolutePath();
                    if (!linkTarget.startsWith(normalisedDestDir)) {
                        throw new IOException(linkKind + " link escapes destination directory: "
                            + entryName + " -> " + linkName);
                    }
                    Files.createDirectories(linkParent);
                    Files.deleteIfExists(resolved);
                    if (entry.isSymbolicLink()) {
                        try {
                            // Keep the relative target from the tar so the tree stays relocatable.
                            Files.createSymbolicLink(resolved, Paths.get(linkName));
                        } catch (UnsupportedOperationException | IOException e) {
                            // Filesystems without symlink support (e.g. Windows without
                            // the privilege): fall back to a copy of the target, which
                            // these tarballs order before the links that reference it.
                            if (Files.exists(linkTarget)) {
                                Files.copy(linkTarget, resolved, StandardCopyOption.REPLACE_EXISTING);
                            } else {
                                throw new IOException("Cannot create symbolic link "
                                    + entryName + " -> " + linkName, e);
                            }
                        }
                    } else {
                        if (!Files.exists(linkTarget)) {
                            throw new IOException("Hard link target missing: "
                                + entryName + " -> " + linkName);
                        }
                        try {
                            Files.createLink(resolved, linkTarget);
                        } catch (UnsupportedOperationException e) {
                            Files.copy(linkTarget, resolved, StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                    continue;
                }

                if (entry.isDirectory()) {
                    Files.createDirectories(resolved);
                    continue;
                }

                // (3) Per-file size cap (declared size).
                long declaredSize = entry.getSize();
                if (declaredSize > maxPerFileBytes) {
                    throw new IOException("Entry exceeds per-file size cap (" + declaredSize
                        + " > " + maxPerFileBytes + " bytes): " + entryName);
                }

                // (4) Pre-check against total cap based on declared size.
                if (runningTotal + Math.max(0, declaredSize) > maxUncompressedTotalBytes) {
                    throw new IOException("Tarball exceeds total uncompressed size cap ("
                        + maxUncompressedTotalBytes + " bytes); refusing extraction");
                }

                // Ensure parent directory exists (and stays inside destDir — implied because
                // resolved is within normalisedDestDir).
                Path parent = resolved.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }

                // Stream-copy with both per-file and running total enforcement
                // (defends against tar entries that lie about their size).
                long bytesWritten = 0L;
                try (OutputStream out = Files.newOutputStream(resolved)) {
                    byte[] buffer = new byte[8192];
                    int bytesRead;
                    while ((bytesRead = tarIn.read(buffer)) != -1) {
                        bytesWritten += bytesRead;
                        if (bytesWritten > maxPerFileBytes) {
                            throw new IOException("Entry " + entryName + " exceeds per-file size cap during streaming");
                        }
                        if (runningTotal + bytesWritten > maxUncompressedTotalBytes) {
                            throw new IOException("Tarball exceeds total uncompressed size cap during streaming");
                        }
                        out.write(buffer, 0, bytesRead);
                    }
                }
                runningTotal += bytesWritten;

                // Set executable permissions for Unix systems
                if (entryName.contains("/bin/") || entryName.endsWith(".so")) {
                    try {
                        resolved.toFile().setExecutable(true);
                    } catch (Exception e) {
                        // Ignore permission errors on Windows
                    }
                }

                if (extractedEntries % 1000 == 0) {
                    logger.debug("Extracted {} entries ({} bytes)...", extractedEntries, runningTotal);
                }
            }

            logger.info("Extraction complete: {} entries, {} bytes uncompressed",
                extractedEntries, runningTotal);
        }
    }

    // ========================================================================
    // SHA-256 verification
    // ========================================================================

    /**
     * Verify that the file at {@code path} hashes to {@code expectedHexSha256}.
     *
     * <p>Uses streaming SHA-256 so memory use stays constant regardless of file size.
     * Comparison is constant-time (via {@link MessageDigest#isEqual}) to avoid leaking
     * partial-match information through timing.
     *
     * @throws IOException if the file is unreadable, the algorithm is unavailable,
     *                     or the hash does not match
     */
    static void verifySha256(Path path, String expectedHexSha256) throws IOException {
        if (expectedHexSha256 == null || expectedHexSha256.isBlank()) {
            throw new IOException("Refusing to extract: no SHA-256 hash configured for downloaded file. "
                + "Configure a hash in PythonDistributionManager.PINNED_SHA256, or set "
                + "-Dignition.python3.skipChecksum=true to override (NOT recommended).");
        }
        String expected = expectedHexSha256.trim().toLowerCase(java.util.Locale.ROOT);

        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 algorithm unavailable (JVM misconfiguration?)", e);
        }

        try (InputStream in = new BufferedInputStream(Files.newInputStream(path));
             DigestInputStream dis = new DigestInputStream(in, digest)) {
            // Just consume — DigestInputStream updates the digest on every read.
            dis.transferTo(java.io.OutputStream.nullOutputStream());
        }

        byte[] actualBytes = digest.digest();
        StringBuilder hex = new StringBuilder(actualBytes.length * 2);
        for (byte b : actualBytes) {
            String h = Integer.toHexString(b & 0xff);
            if (h.length() == 1) {
                hex.append('0');
            }
            hex.append(h);
        }
        String actual = hex.toString();

        if (!MessageDigest.isEqual(
                expected.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                actual.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            throw new IOException("SHA-256 mismatch: expected=" + expected + ", actual=" + actual);
        }
    }

    /**
     * Pinned SHA-256 hashes for python-build-standalone tarballs.
     *
     * <p>Keys are the URLs declared in {@link #AVAILABLE_DISTRIBUTIONS} and
     * {@link #DISTRIBUTION_URLS}. Values are lower-case hex SHA-256.
     *
     * <p>The hashes are sourced from the upstream {@code .sha256} sidecar files
     * published next to each release tarball at
     * <a href="https://github.com/astral-sh/python-build-standalone/releases">github.com/astral-sh/python-build-standalone/releases</a>.
     * Entries without a real hash
     * intentionally remain {@code null} so {@link #verifySha256} refuses to
     * extract them — operators must opt-in to skip verification by setting
     * {@code -Dignition.python3.skipChecksum=true}.
     *
     * <p><b>To add or update a hash</b>: download the matching {@code .sha256}
     * sidecar from the GitHub release, paste the hex string here, and rebuild.
     */
    static final Map<String, String> PINNED_SHA256 = new HashMap<>();
    static {
        // SHA-256 of each tarball, from the SHA256SUMS file published with release 20261215.
        // The legacy single-version URLs are the 3.11 entries below, so one pin covers both.
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-pc-windows-msvc-install_only.tar.gz",
                "5a58e2f6b1dae96d8c6494b9d6452ef428498a6513a6097a157a6569f7aeb489");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz",
                "ef9f5f57239a37e2b2cb0d8b46224e0d42726a6cf052eb66031674138bc35388");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.11.18+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz",
                "5600ee81f8844e91c346836cacb9bfd25fb049a1c7c39441388cb3db1040f442");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.11.18+20261215-x86_64-apple-darwin-install_only.tar.gz",
                "7131faaefc67e6ac91fe6358c332997b1978e8bffc4d7f876f6c4cc9405b9be3");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.11.18+20261215-aarch64-apple-darwin-install_only.tar.gz",
                "d9fcb9ccd4e3bc66bc775bdf595789bc5bd1a12716d2742a0f071e7f8502446f");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.12.16+20261215-x86_64-pc-windows-msvc-install_only.tar.gz",
                "b5bd28026facbca690b9bd546d98e638a1fa9351298de0896f0d31073c4e7a81");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.12.16+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz",
                "bcf13b51a5db1de95ae4e72498c0d46f14dd79a7fee55b58cb7f4166687b9093");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.12.16+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz",
                "71bdb4f0109369e12e46517eaf12b0b665164afa7742845e7bca9344ae66e7ae");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.12.16+20261215-x86_64-apple-darwin-install_only.tar.gz",
                "b97d29d167d50b9e266b853edfcf8a2ff7923fb063cdf72c7e8f62e4ea9fc2f6");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.12.16+20261215-aarch64-apple-darwin-install_only.tar.gz",
                "8f49cf65aeaf5f9e412ba809c8fd298bdd062e51995dcbe68fc566d70495ead4");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.13.18+20261215-x86_64-pc-windows-msvc-install_only.tar.gz",
                "92289fa6f7d1a60d0f2d16518af4e18061a6a2f9408876ff8b74a7c7e87c212b");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.13.18+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz",
                "f047c0214cc4e037b2189b0d48be9e499bb51d8342fe981d4584b2e1414f9740");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.13.18+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz",
                "afa942232391bfac4d2be350fc27cb5d9cff324ec3f1e6c512d7d3d9d59d8737");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.13.18+20261215-x86_64-apple-darwin-install_only.tar.gz",
                "7acd7e68e2acfc14a3ef90b9b542083a098cd2a34372827cc3169482b7516391");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.13.18+20261215-aarch64-apple-darwin-install_only.tar.gz",
                "181427362c2020b901e316118aecf7f1c8960a5cba34981c597e2dde35b01793");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.14.11+20261215-x86_64-pc-windows-msvc-install_only.tar.gz",
                "39653187e85c3a2adb2367e20129da5f8a643625ff2d4b39296d865d9ce088e9");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.14.11+20261215-x86_64-unknown-linux-gnu-install_only.tar.gz",
                "a4077fcbc4043af06bde0e6739bacc660dcbacb52d39d0f69287031f6113d018");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.14.11+20261215-aarch64-unknown-linux-gnu-install_only.tar.gz",
                "5426f31ae33f3ace9fed4fea4a381ba8d2592792778933de9e44ca20e2a1805c");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.14.11+20261215-x86_64-apple-darwin-install_only.tar.gz",
                "addf05290dabf0e21a07d7e623529e5beda6df65d1e7b8d3118a04e5862be4c4");
        PINNED_SHA256.put(RELEASE_BASE + "cpython-3.14.11+20261215-aarch64-apple-darwin-install_only.tar.gz",
                "1484d8e95022ead98930a7adb668a33f318c23e99ac148b416d8b9c31f37fcd9");
    }

    /**
     * @return the pinned SHA-256 hash for {@code url}, or {@code null} if no hash is pinned.
     */
    static String getPinnedSha256(String url) {
        return PINNED_SHA256.get(url);
    }

    /**
     * Verify a downloaded tarball against its pinned SHA-256 (if any).
     *
     * <p>Behaviour matrix:
     * <ul>
     *   <li>pinned hash present, file matches → {@code return} normally;</li>
     *   <li>pinned hash present, file mismatches → throws {@link IOException};</li>
     *   <li>no pinned hash, system property
     *       {@code -Dignition.python3.skipChecksum=true} → log warning and continue;</li>
     *   <li>no pinned hash, no opt-in → throw {@link IOException} (default-deny).</li>
     * </ul>
     */
    void verifyDownloadedTarball(Path downloadPath, String url) throws IOException {
        String pinned = getPinnedSha256(url);
        boolean skipChecksum = Boolean.parseBoolean(
            System.getProperty("ignition.python3.skipChecksum", "false"));

        if (pinned == null) {
            if (skipChecksum) {
                logger.warn("No pinned SHA-256 for {} and -Dignition.python3.skipChecksum=true; "
                    + "proceeding WITHOUT integrity check (NOT recommended for production).", url);
                return;
            }
            throw new IOException("No pinned SHA-256 for download URL " + url
                + "; refusing to extract. Set -Dignition.python3.skipChecksum=true "
                + "to override (NOT recommended), or pin the hash in PythonDistributionManager.PINNED_SHA256.");
        }

        verifySha256(downloadPath, pinned);
        logger.info("SHA-256 verified for {} ({} bytes)", url, Files.size(downloadPath));
    }

    /**
     * Detect operating system
     */
    String detectOS() {
        String os = System.getProperty("os.name").toLowerCase();
        String arch = System.getProperty("os.arch").toLowerCase();

        if (os.contains("win")) {
            return "windows";
        } else if (os.contains("mac")) {
            if (arch.contains("aarch64") || arch.contains("arm")) {
                return "macos-arm64";
            } else {
                return "macos-x64";
            }
        } else {
            // An ARM Linux gateway (a Raspberry Pi, a Graviton instance) used to be sent the x86_64
            // build, which cannot run there.
            return (arch.contains("aarch64") || arch.contains("arm64")) ? "linux-arm64" : "linux";
        }
    }

    /**
     * Get installation status (legacy, includes multi-version info)
     */
    public Map<String, Object> getStatus() {
        Map<String, Object> status = new HashMap<>();

        status.put("os", detectOS());
        status.put("embeddedInstalled", isEmbeddedPythonInstalled());
        status.put("pythonDir", pythonDir.toString());
        status.put("distributionsDir", distributionsDir.toString());
        status.put("autoDownload", autoDownload);
        status.put("installedVersions", getInstalledVersions());
        status.put("availableVersions", getAvailableDownloadVersions());

        // Check for virtual environment
        String venvPath = detectVirtualEnv();
        if (venvPath != null) {
            status.put("usingVenv", true);
            status.put("venvPath", venvPath);
        } else {
            status.put("usingVenv", false);
        }

        try {
            String pythonPath = getPythonPath();
            status.put("pythonPath", pythonPath);
            status.put("available", true);
        } catch (IOException e) {
            status.put("available", false);
            status.put("error", e.getMessage());
        }

        return status;
    }

    /**
     * Get the currently configured virtual environment path, if any.
     *
     * @return Virtual environment root directory, or null if not using venv
     */
    public String getVirtualEnvPath() {
        String venvDir = System.getProperty("ignition.python3.venv");
        if (venvDir != null && !venvDir.isEmpty()) {
            Path venvPath = Path.of(venvDir);
            if (Files.exists(venvPath)) {
                return venvDir;
            }
        }

        // Check if python3.path points to a venv
        String pythonPath = System.getProperty("ignition.python3.path");
        if (pythonPath != null && !pythonPath.isEmpty()) {
            Path path = Path.of(pythonPath);
            if (path.getParent() != null) {
                Path parentDir = path.getParent();
                String parentName = parentDir.getFileName().toString();

                if ("bin".equals(parentName) || "Scripts".equals(parentName)) {
                    Path possibleVenvRoot = parentDir.getParent();
                    if (possibleVenvRoot != null) {
                        Path pyvenvCfg = possibleVenvRoot.resolve("pyvenv.cfg");
                        if (Files.exists(pyvenvCfg)) {
                            return possibleVenvRoot.toString();
                        }
                    }
                }
            }
        }

        return null;
    }

    /**
     * Force reinstall of embedded Python (for troubleshooting)
     */
    public void reinstall() throws IOException {
        logger.info("Reinstalling embedded Python...");

        // Delete existing installation
        if (Files.exists(pythonDir)) {
            deleteDirectory(pythonDir);
        }

        Files.createDirectories(pythonDir);

        // Download and install
        downloadAndInstall();
    }

    /**
     * Get the distributions directory path.
     *
     * @return path to the distributions directory
     */
    public Path getDistributionsDir() {
        return distributionsDir;
    }

    /**
     * Delete directory recursively
     */
    private void deleteDirectory(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }

        Files.walk(directory)
                .sorted((a, b) -> -a.compareTo(b)) // Reverse order for bottom-up deletion
                .forEach(path -> {
                    try {
                        Files.delete(path);
                    } catch (IOException e) {
                        logger.warn("Failed to delete: {}", path);
                    }
                });
    }

    // ========================================================================
    // Progress notification helpers
    // ========================================================================

    private void notifyProgress(String version, String stage, int percent, String message) {
        InstallProgressListener listener = this.progressListener;
        if (listener != null) {
            try {
                listener.onProgress(version, stage, percent, message);
            } catch (Exception e) {
                logger.warn("Progress listener error", e);
            }
        }
    }

    private void notifyComplete(String version, boolean success, String message) {
        InstallProgressListener listener = this.progressListener;
        if (listener != null) {
            try {
                listener.onComplete(version, success, message);
            } catch (Exception e) {
                logger.warn("Progress listener error", e);
            }
        }
    }
}
