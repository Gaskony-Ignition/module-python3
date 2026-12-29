package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.common.gson.Gson;
import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.inductiveautomation.ignition.common.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Manages bundled Python packages for offline installation.
 * <p>
 * Bundles .whl files in module resources and installs them to the Python environment
 * on demand, enabling offline/air-gapped deployment.
 * </p>
 *
 * <p>Features:</p>
 * <ul>
 *   <li>Platform-specific wheel extraction (Windows x64, Linux x64)</li>
 *   <li>Package installation via pip</li>
 *   <li>Installation tracking and verification</li>
 *   <li>Support for package bundles (e.g., "web" includes requests + dependencies)</li>
 * </ul>
 *
 * @since v2.3.0
 */
public class Python3PackageManager {

    private static final Logger logger = LoggerFactory.getLogger(Python3PackageManager.class);
    private static final Gson GSON = new Gson();

    /**
     * PEP 503 normalised distribution name with optional version specifier.
     * <p>
     * Used to reject argument-injection attempts against pip. Specs that do not
     * match this pattern (or that start with {@code -}) are refused before being
     * passed to {@code python -m pip ...}.
     * </p>
     * <ul>
     *   <li>Name: starts with alphanumeric, then alphanumeric / {@code .} / {@code _} / {@code -}.</li>
     *   <li>Optional version: one of {@code ==}, {@code &gt;=}, {@code &lt;=}, {@code !=}, {@code ~=}, {@code &gt;}, {@code &lt;}
     *       followed by version characters {@code A-Za-z0-9.+!*}.</li>
     * </ul>
     */
    static final Pattern PACKAGE_SPEC_PATTERN =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*([=<>!~]=?[A-Za-z0-9.+!*]+)?$");

    /**
     * Validate a user-supplied pip package spec.
     * <p>
     * pip parses any argument starting with {@code -} as an option (e.g.
     * {@code --index-url=http://attacker/}), so {@link ProcessBuilder} alone is
     * not sufficient — we must pre-validate before invoking pip and additionally
     * insert a {@code --} separator on the command line.
     * </p>
     *
     * @param spec package specifier (e.g., {@code "requests"}, {@code "numpy==1.26.2"})
     * @return {@code true} if the spec is safe to pass to pip
     */
    static boolean isValidPackageSpec(String spec) {
        if (spec == null) {
            return false;
        }
        String trimmed = spec.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("-")) {
            return false;
        }
        return PACKAGE_SPEC_PATTERN.matcher(trimmed).matches();
    }

    private final Path moduleDataDir;
    private final Path packagesDir;
    private final Path installedPackagesFile;
    private final String pythonExecutable;
    private final Supplier<List<String>> allPythonExecutablesSupplier;

    private Map<String, PackageInfo> packageCatalog;
    private Set<String> installedPackages;

    /** How long one pip run may take: a large package from PyPI on a slow link is minutes. */
    private final long pipSeconds = pipLimit(Long.getLong("ignition.python3.pip.timeout.seconds", 600));

    private static long pipLimit(long set) {
        return set < 1 ? 600 : set;   // nothing or less would stop every pip run at once
    }

    /**
     * Creates a new package manager that only ever targets a single Python executable.
     *
     * @param moduleDataDir    Directory for module data
     * @param pythonExecutable Path to Python executable
     */
    public Python3PackageManager(Path moduleDataDir, String pythonExecutable) {
        this(moduleDataDir, pythonExecutable, null);
    }

    /**
     * Creates a new package manager that installs/uninstalls packages across EVERY
     * installed Python distribution, not just the primary one (v4.5.1).
     *
     * <p>{@code pythonExecutable} remains the PRIMARY/default distribution: it is used
     * for catalog reads, {@link #verifyPackages()}, {@link #getStatus()}, and is the
     * sole determinant of overall install/uninstall success (so behaviour for
     * single-distribution gateways never regresses). {@code allPythonExecutablesSupplier}
     * is consulted live at the start of every install/uninstall — since distributions can
     * be added or removed at runtime — and any additional distributions it returns are
     * treated as best-effort: a failure on a secondary distribution is logged at WARN but
     * does not fail the operation.</p>
     *
     * @param moduleDataDir                  Directory for module data
     * @param pythonExecutable               Path to the PRIMARY/default Python executable
     * @param allPythonExecutablesSupplier   supplies the executables of every currently
     *                                       installed distribution (including the primary,
     *                                       if present — duplicates are de-duplicated); may
     *                                       be {@code null} to only ever target the primary
     * @since v4.5.1
     */
    public Python3PackageManager(Path moduleDataDir, String pythonExecutable,
            Supplier<List<String>> allPythonExecutablesSupplier) {
        this.moduleDataDir = moduleDataDir;
        this.packagesDir = moduleDataDir.resolve("packages");
        this.installedPackagesFile = moduleDataDir.resolve("installed-packages.json");
        this.pythonExecutable = pythonExecutable;
        this.allPythonExecutablesSupplier = allPythonExecutablesSupplier;

        try {
            Files.createDirectories(packagesDir);
            removeOldInstallLeftovers();
            loadPackageCatalog();
            loadInstalledPackages();
        } catch (IOException e) {
            logger.error("Failed to initialize package manager", e);
            this.packageCatalog = new HashMap<>();
            this.installedPackages = new HashSet<>();
        }
    }

    /**
     * Get the primary Python executable plus every other installed distribution's
     * executable (read live from {@link #allPythonExecutablesSupplier}), de-duplicated,
     * primary first.
     *
     * @since v4.5.1
     */
    private List<String> getAllPythonExecutables() {
        List<String> result = new ArrayList<>();
        result.add(pythonExecutable);
        if (allPythonExecutablesSupplier != null) {
            try {
                List<String> extra = allPythonExecutablesSupplier.get();
                if (extra != null) {
                    for (String exe : extra) {
                        if (exe != null && !exe.isBlank() && !result.contains(exe)) {
                            result.add(exe);
                        }
                    }
                }
            } catch (Exception e) {
                logger.warn("Failed to read list of installed Python distributions;"
                        + " only the primary distribution will be targeted", e);
            }
        }
        return result;
    }

    /**
     * Load package catalog from packages.json resource.
     */
    private void loadPackageCatalog() throws IOException {
        try (InputStream is = getClass().getResourceAsStream("/packages.json")) {
            if (is == null) {
                logger.warn("packages.json not found in resources, package catalog empty");
                packageCatalog = new HashMap<>();
                return;
            }

            String json = new BufferedReader(new InputStreamReader(is))
                    .lines()
                    .reduce("", (a, b) -> a + b);

            packageCatalog = GSON.fromJson(json,
                    new TypeToken<Map<String, PackageInfo>>() {
                    }.getType());

            // a bundle's size is what the module carries for it on this platform, read from the files, never written down
            String platform = detectPlatform();
            List<String> bundled = forInterpreter(listBundledWheels(platform), pythonBuild());
            for (Map.Entry<String, PackageInfo> entry : packageCatalog.entrySet()) {
                try {
                    entry.getValue().sizeMb = bundledSizeMb(platform, bundled, entry.getValue().pipPackages);
                } catch (IOException | RuntimeException e) {
                    // a size is only shown: the bundle stays in the catalogue without one
                    logger.warn("No size for the {} bundle: {}", entry.getKey(), e.toString());
                    entry.getValue().sizeMb = 0;
                }
            }

            logger.info("Loaded package catalog: {} packages", packageCatalog.size());
        }
    }

    /**
     * Load list of installed packages from tracking file.
     */
    private void loadInstalledPackages() {
        installedPackages = new HashSet<>();

        if (!Files.exists(installedPackagesFile)) {
            return;
        }

        try {
            String json = Files.readString(installedPackagesFile);
            installedPackages = GSON.fromJson(json, new TypeToken<Set<String>>() {
            }.getType());
            logger.info("Loaded installed packages: {}", installedPackages);
        } catch (IOException e) {
            logger.error("Failed to load installed packages file", e);
        }
    }

    /**
     * Save installed packages to tracking file.
     */
    private void saveInstalledPackages() {
        try {
            String json = GSON.toJson(installedPackages);
            Files.writeString(installedPackagesFile, json);
        } catch (IOException e) {
            logger.error("Failed to save installed packages file", e);
        }
    }

    /**
     * Get package catalog (available packages).
     *
     * @return Map of package name to package info
     */
    public Map<String, PackageInfo> getPackageCatalog() {
        return new HashMap<>(packageCatalog);
    }

    /**
     * Get list of installed package names.
     *
     * @return Set of installed package names
     */
    public Set<String> getInstalledPackages() {
        return new HashSet<>(installedPackages);
    }

    /**
     * Check if a package is installed.
     *
     * @param packageName Package name
     * @return True if installed
     */
    public boolean isInstalled(String packageName) {
        return installedPackages.contains(packageName);
    }

    /**
     * Install a package bundle by name.
     *
     * @param packageName Package bundle name (e.g., "jedi", "web", "datascience")
     * @return Installation result
     */
    public InstallResult installPackage(String packageName) {
        logger.info("Installing package: {}", packageName);

        PackageInfo packageInfo = packageCatalog.get(packageName);
        if (packageInfo == null) {
            return new InstallResult(false,
                    "Package not found in catalog: " + packageName, new ArrayList<>());
        }

        // Check if already installed
        if (isInstalled(packageName)) {
            logger.info("Package {} already installed, skipping", packageName);
            return new InstallResult(true, "Already installed", new ArrayList<>());
        }

        try {
            // the bundled files, not the names in packages.json, are what is bundled; the choice is made for each Python,
            // since what one can use another may not
            String platform = detectPlatform();
            List<String> pythons = getAllPythonExecutables();
            BundleResult primary = installBundle(pythons.get(0), pythonBuild(), platform, packageInfo.pipPackages);
            if (primary.error != null) {
                if (primary.installed) {
                    // there, so listed and removable; not a package named as its bundle is (jedi), which would say all of it is
                    packageInfo.pipPackages.stream().filter(name -> !name.equals(packageName)).forEach(installedPackages::add);
                    saveInstalledPackages();
                }
                return new InstallResult(false, primary.error, new ArrayList<>());
            }
            List<String> failedElsewhere = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            if (primary.warning != null) {
                warnings.add(pythons.get(0) + ": " + primary.warning);
            }
            for (String python : pythons.subList(1, pythons.size())) {
                BundleResult other = installBundle(python, askBuild(python), platform, packageInfo.pipPackages);
                if (other.error != null) {
                    logger.warn("Bundle {} into secondary distribution {}: {}", packageName, python, other.error);
                    failedElsewhere.add(python + ": " + other.error);
                }
                if (other.warning != null) {
                    warnings.add(python + ": " + other.warning);
                }
            }

            installedPackages.add(packageName);
            saveInstalledPackages();

            String summary = "Successfully installed " + packageName + " into " + (pythons.size() - failedElsewhere.size())
                    + " of " + pythons.size() + " Python(s)."
                    + (failedElsewhere.isEmpty() ? "" : " It could NOT be installed into: " + String.join("; ", failedElsewhere))
                    + (warnings.isEmpty() ? "" : " Warning: " + String.join("; ", warnings));
            logger.info(summary);
            return new InstallResult(true, summary, primary.what);

        } catch (Exception e) {
            logger.error("Failed to install package: {}", packageName, e);
            return new InstallResult(false, "Installation failed: " + e.getMessage(), new ArrayList<>());
        }
    }

    /**
     * Install a package directly from PyPI using pip.
     * Unlike installPackage() which uses bundled wheels, this downloads from PyPI.
     *
     * @param packageSpec Package name, optionally with version (e.g., "numpy", "numpy==1.26.2")
     * @return Installation result
     * @since v3.6.1
     */
    public InstallResult pipInstallFromPyPI(String packageSpec) {
        logger.info("Installing from PyPI: {}", packageSpec);

        // Defence in depth: reject argument-injection attempts (e.g. --index-url=...)
        // before invoking pip. ProcessBuilder doesn't shell-escape, but pip itself
        // parses any argument starting with `-` as an option, so a malicious spec
        // can re-point pip at an attacker-controlled index.
        if (!isValidPackageSpec(packageSpec)) {
            logger.warn("Rejected invalid pip package spec: {}", packageSpec);
            return new InstallResult(false,
                    "Invalid package spec. Must match PEP 503 name with optional version (e.g. 'requests', 'numpy==1.26.2').",
                    new ArrayList<>());
        }
        String safeSpec = packageSpec.trim();

        // v4.5.1: install into EVERY installed distribution, not just the primary.
        // Overall success/failure is determined solely by the primary distribution
        // (index 0) so single-distribution gateways behave exactly as before;
        // secondary distributions are best-effort (e.g. no matching wheel for that
        // Python version is a WARN, not a failure of the whole operation).
        List<String> pythons = getAllPythonExecutables();
        PipResult primaryResult = runPipInstall(pythons.get(0), safeSpec);
        List<String> failedElsewhere = new ArrayList<>();

        for (int i = 1; i < pythons.size(); i++) {
            String exe = pythons.get(i);
            PipResult secondaryResult = runPipInstall(exe, safeSpec);
            if (secondaryResult.success) {
                logger.info("Installed {} into secondary distribution: {}", safeSpec, exe);
            } else {
                logger.warn("Failed to install {} into secondary distribution {}: {}",
                        safeSpec, exe, secondaryResult.message);
                failedElsewhere.add(exe + ": " + explainPipFailure(secondaryResult.message));
            }
        }

        if (primaryResult.success) {
            // Extract package name (without version spec) for tracking
            String baseName = safeSpec.split("[=<>!\\[\\]]")[0].trim();
            installedPackages.add(baseName);
            saveInstalledPackages();

            logger.info("Successfully installed from PyPI: {}", safeSpec);
            List<String> installed = new ArrayList<>();
            installed.add(safeSpec);
            // Say which Pythons did not get it; "success" used to hide that.
            String msg = "Successfully installed " + safeSpec + " into " + (pythons.size() - failedElsewhere.size())
                    + " of " + pythons.size() + " Python(s)."
                    + (failedElsewhere.isEmpty() ? "" : " It could NOT be installed into: " + String.join("; ", failedElsewhere));
            return new InstallResult(true, msg, installed);
        } else {
            logger.error("pip install failed for {} on primary distribution ({}): {}",
                    safeSpec, pythons.get(0), primaryResult.message);
            return new InstallResult(false, "Installation failed: " + explainPipFailure(primaryResult.message), new ArrayList<>());
        }
    }

    /** pip's own refusal on an operating-system Python (PEP 668) in words that say what to do. */
    static String explainPipFailure(String message) {
        if (message != null && message.contains("externally-managed-environment")) {
            return "this Python belongs to the operating system and refuses pip installs (PEP 668). Point the module at a "
                    + "virtual environment (-Dignition.python3.venv=/path/to/venv) or let it download its own Python.";
        }
        return message;
    }

    /**
     * Run {@code pip install} for a single package spec against a single Python
     * executable. Pure I/O helper — no state mutation — so both the primary and
     * secondary distributions can share it.
     *
     * @since v4.5.1
     */
    private PipResult runPipInstall(String pythonExe, String safeSpec) {
        List<String> command = List.of(
                pythonExe,
                "-m", "pip", "install",
                "--disable-pip-version-check",
                "--no-input",
                "--",                // end-of-options marker; pip won't parse safeSpec as a flag
                safeSpec
        );
        return executeProcess(command, pipSeconds);
    }

    /**
     * Uninstall a pip package by name (works for both catalog and PyPI packages).
     *
     * @param packageName Package name
     * @return True if successfully uninstalled
     * @since v3.6.1
     */
    public boolean pipUninstall(String packageName) {
        logger.info("Uninstalling pip package: {}", packageName);
        boolean result = uninstallPipPackage(packageName);
        if (result) {
            installedPackages.remove(packageName);
            saveInstalledPackages();
        }
        return result;
    }

    /**
     * Uninstall a package by name.
     * <p>
     * If {@code packageName} is a catalog bundle key (e.g. {@code jedi},
     * {@code web}, {@code datascience}) every pip package in the bundle is
     * uninstalled. Otherwise — the common case for a package that was installed
     * individually from PyPI and recorded under its bare name (e.g.
     * {@code pandas}) — it falls back to a direct single-package pip uninstall.
     * Both paths remove the package from every installed distribution and from
     * {@code installed-packages.json} (v4.5.2 — fixes install/uninstall
     * asymmetry where individually-installed packages could never be removed).
     * </p>
     *
     * @param packageName Package bundle name or individual PyPI package name
     * @return True if successfully uninstalled
     */
    public boolean uninstallPackage(String packageName) {
        logger.info("Uninstalling package: {}", packageName);

        if (!isInstalled(packageName)) {
            logger.warn("Package {} not installed, skipping uninstall", packageName);
            return true;
        }

        PackageInfo packageInfo = packageCatalog.get(packageName);
        if (packageInfo == null) {
            // Not a catalog bundle — this is an individually-installed PyPI
            // package recorded under its bare name. Uninstall it as a single
            // pip package (pipUninstall runs across ALL installed distributions
            // and updates installed-packages.json on success).
            logger.info("Package {} is not a catalog bundle; uninstalling as a single pip package",
                    packageName);
            return pipUninstall(packageName);
        }

        try {
            // Uninstall each package in the bundle
            for (String pipPackage : packageInfo.pipPackages) {
                boolean success = uninstallPipPackage(pipPackage);
                if (!success) {
                    logger.warn("Failed to uninstall pip package: {}", pipPackage);
                    // Continue with other packages
                }
            }

            // Remove from installed set, with any of its packages recorded by name (a failed attempt, a PyPI install)
            installedPackages.remove(packageName);
            installedPackages.removeAll(packageInfo.pipPackages);
            saveInstalledPackages();

            logger.info("Successfully uninstalled package: {}", packageName);
            return true;

        } catch (Exception e) {
            logger.error("Failed to uninstall package: {}", packageName, e);
            return false;
        }
    }

    /**
     * Verify installed packages (check they're actually available to Python).
     *
     * @return Map of package name to verification status
     */
    public Map<String, Boolean> verifyPackages() {
        Map<String, Boolean> results = new HashMap<>();

        for (String packageName : installedPackages) {
            PackageInfo info = packageCatalog.get(packageName);
            if (info == null) {
                results.put(packageName, false);
                continue;
            }

            // Try importing the primary module
            boolean verified = verifyPythonImport(info.importName);
            results.put(packageName, verified);
        }

        return results;
    }

    /**
     * The wheels of {@code wheels} that the Python which answered {@code build} (see {@link #askBuild}) can use: what the
     * installer takes for that Python, and what a bundle's size counts. A wheel's name ends
     * {@code -<python tags>-<abi tags>-<platform tags>.whl}; all three must fit. The rest come from PyPI.
     */
    static List<String> forInterpreter(List<String> wheels, String build) {
        // "linux-x86_64 cp311-cp311": the platform, then the python and ABI tags
        int space = build.indexOf(' ');
        String[] tags = build.substring(space + 1).split("-");
        boolean told = space > 0 && tags.length == 2;
        String platform = told ? build.substring(0, space) : "";
        String python = told ? tags[0] : "";
        String abi = told ? tags[1] : "";
        return wheels.stream().filter(w -> fits(w, platform, python, abi)).collect(java.util.stream.Collectors.toList());
    }

    private static boolean fits(String wheel, String platform, String python, String abi) {
        String[] parts = wheel.substring(0, wheel.length() - ".whl".length()).split("-");
        if (parts.length < 5) {
            return false;
        }
        List<String> pythons = List.of(parts[parts.length - 3].split("\\."));
        List<String> abis = List.of(parts[parts.length - 2].split("\\."));
        List<String> platforms = List.of(parts[parts.length - 1].split("\\."));
        if (abis.contains("none") && platforms.contains("any")) {
            // pure Python: any Python 3, or the very version it names
            return pythons.contains("py3") || pythons.contains(python.replaceFirst("^cp", "py"));
        }
        return pythons.contains(python) && (abis.contains(abi) || abis.contains("none"))
                && platforms.stream().anyMatch(p -> platform.equals("win-amd64") ? p.equals("win_amd64")
                        : platform.equals("linux-x86_64") && p.endsWith("_x86_64")
                                && (p.startsWith("manylinux") || p.startsWith("linux")));
    }

    /** Single quotes only: Java does not pass double quotes through intact on Windows. */
    private static final String ASK_BUILD = String.join("\n",
            "import sys, sysconfig",
            "name = sys.implementation.name",
            "tag = ('cp' if name == 'cpython' else name) + '%d%d' % sys.version_info[:2]",
            "abi = tag + ('t' if sysconfig.get_config_var('Py_GIL_DISABLED') else '')",
            "print(sysconfig.get_platform(), tag + '-' + abi)");

    private String pythonBuild;

    /** What the primary Python was built for, asked once: see {@link #askBuild}. */
    synchronized String pythonBuild() {
        if (pythonBuild == null) {
            String said = askBuild(pythonExecutable);
            pythonBuild = said.isEmpty() ? null : said;
            return said;
        }
        return pythonBuild;
    }

    /**
     * What a Python itself says it was built for, not the JVM's architecture (Windows on ARM runs an x64 Python, which
     * takes the x64 wheels): its platform, then its python and ABI tags. Empty when it cannot be asked.
     */
    private static String askBuild(String python) {
        try {
            Process process = new ProcessBuilder(python, "-c", ASK_BUILD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            } else if (process.exitValue() == 0) {
                return new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
            }
            logger.warn("Could not ask {} what it was built for: only the pure Python wheels are used", python);
        } catch (IOException e) {
            logger.warn("Could not ask {} what it was built for, only the pure Python wheels are used: {}", python, e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "";
    }

    /** Where a bundled wheel is read from. */
    java.net.URL bundledWheel(String platform, String wheel) {
        return getClass().getResource("/python-packages/" + platform + "/" + wheel);
    }

    /** The bundled wheels of {@code pipPackages} on a platform, in MB to one decimal. */
    private double bundledSizeMb(String platform, List<String> bundled, List<String> pipPackages) throws IOException {
        long bytes = 0;
        for (String pipName : pipPackages) {
            String wheel = findBundledWheel(bundled, pipName);
            if (wheel != null) {
                bytes += resourceSize(bundledWheel(platform, wheel));
            }
        }
        return Math.round(bytes * 10 / 1048576.0) / 10.0;
    }

    /** The size of a resource, in a folder or in a jar. */
    static long resourceSize(java.net.URL url) throws IOException {
        java.net.URLConnection connection = url.openConnection();
        connection.setUseCaches(false);   // closing it must not close a jar others share
        try (InputStream in = connection.getInputStream()) {
            return connection.getContentLengthLong();
        }
    }

    /**
     * List the wheel files actually bundled under {@code /python-packages/<platform>/}.
     * Works whether the resources are inside the module jar (production) or on a
     * plain classpath directory (unit tests / IDE). (v4.3.5 — see installPackage.)
     */
    List<String> listBundledWheels(String platform) {
        String prefix = "python-packages/" + platform + "/";
        List<String> wheels = new ArrayList<>();
        try {
            java.net.URL url = getClass().getResource("/" + prefix);
            if (url == null) {
                logger.warn("No bundled wheel directory for platform: {}", platform);
                return wheels;
            }
            if ("jar".equals(url.getProtocol())) {
                java.net.JarURLConnection conn = (java.net.JarURLConnection) url.openConnection();
                conn.setUseCaches(false);   // the jar closed below is then this call's own
                try (java.util.jar.JarFile jar = conn.getJarFile()) {
                    java.util.Enumeration<java.util.jar.JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement().getName();
                        if (name.startsWith(prefix) && name.endsWith(".whl")) {
                            wheels.add(name.substring(prefix.length()));
                        }
                    }
                }
            } else {
                Path dir = Path.of(url.toURI());
                try (var stream = Files.list(dir)) {
                    stream.map(p -> p.getFileName().toString())
                          .filter(n -> n.endsWith(".whl"))
                          .forEach(wheels::add);
                }
            }
        } catch (Exception e) {
            logger.error("Failed to list bundled wheels for platform: {}", platform, e);
        }
        Collections.sort(wheels);
        return wheels;
    }

    /**
     * Find the bundled wheel for a pip package name, or {@code null} if none.
     * Both sides are normalised per PEP 503 (lowercase, {@code -}/{@code .} → {@code _})
     * because wheel filenames use underscores where pip names use hyphens
     * (e.g. pip {@code python-dateutil} ↔ wheel {@code python_dateutil-2.9.0...whl}).
     */
    static String findBundledWheel(List<String> bundledWheels, String pipName) {
        String want = pipName.toLowerCase().replace('-', '_').replace('.', '_');
        for (String wheel : bundledWheels) {
            int dash = wheel.indexOf('-');
            if (dash <= 0) {
                continue;
            }
            String dist = wheel.substring(0, dash).toLowerCase().replace('-', '_').replace('.', '_');
            if (dist.equals(want)) {
                return wheel;
            }
        }
        return null;
    }

    /** How a bundle went into one Python: {@code error} is null when it worked, {@code installed} false if pip did nothing. */
    private static final class BundleResult {
        String error;
        boolean installed;
        String warning;   // what pip check said that is not a reason to fail the install
        List<String> what = new ArrayList<>();   // the bundled wheels if it needed no index, else the package names
    }

    /**
     * Installs a bundle into one Python with a single pip call, so pip resolves every package and dependency together and a
     * failed one installs nothing: first from the bundled wheels that Python can use, with no index; if that is not enough,
     * with PyPI as well. Packages already there are not upgraded. {@code pip check} runs before and after, and only what it
     * did not already report fails the install.
     */
    private BundleResult installBundle(String python, String build, String platform, List<String> pipPackages)
            throws IOException {
        BundleResult result = new BundleResult();
        List<String> usable = forInterpreter(listBundledWheels(platform), build);
        Path links = Files.createTempDirectory(packagesDir, "links-");   // only what this Python can use
        try {
            List<String> wheels = new ArrayList<>();
            List<String> notBundled = new ArrayList<>();
            for (String pipName : pipPackages) {
                String wheel = findBundledWheel(usable, pipName);
                if (wheel == null) {
                    notBundled.add(pipName);
                    continue;
                }
                try (InputStream in = bundledWheel(platform, wheel).openStream()) {
                    Files.copy(in, links.resolve(wheel));
                }
                wheels.add(wheel);
            }
            PipResult before = pipCheck(python);
            PipResult pip = null;
            if (notBundled.isEmpty()) {
                pip = executeProcess(bundleInstall(python, links, pipPackages, "--no-index"), pipSeconds);
                result.what = wheels;
            }
            if (pip == null || !pip.success) {
                pip = executeProcess(bundleInstall(python, links, pipPackages), pipSeconds);
                result.what = pipPackages;
            }
            if (!pip.success) {
                String why = explainPipFailure(pip.message);
                result.error = notBundled.isEmpty() ? "pip could not install the bundle: " + why
                        : "'" + String.join("', '", notBundled) + "' is not bundled for this Python (" + platform + ", " + build
                        + ") and PyPI install failed: " + why;
                return result;
            }
            result.installed = true;
            judgeConflicts(before, pipCheck(python), result);
            return result;
        } finally {
            removeLinks(links);
        }
    }

    private PipResult pipCheck(String python) {
        return executeProcess(List.of(python, "-m", "pip", "check", "--disable-pip-version-check"), pipSeconds);
    }

    /** Fails {@code result} for what {@code pip check} says now and did not say before; the rest is a warning. */
    private static void judgeConflicts(PipResult before, PipResult after, BundleResult result) {
        if (!after.ran) {
            result.warning = "pip check could not be run, so conflicts were not checked: " + after.message;
        } else if (!after.success) {
            Map<String, String> found = conflicts(after.output);
            if (found.isEmpty()) {
                result.warning = "pip check failed without naming a conflict, so conflicts were not checked: " + after.message;
            } else if (!before.ran || !before.success && conflicts(before.output).isEmpty()) {
                result.warning = "pip check reports conflicts, and whether they were there before is not known (it could not"
                        + " be run first: " + before.message + "): " + String.join(" ", found.values());
            } else {
                String all = String.join(" ", found.values());
                found.keySet().removeAll(before.success ? Set.of() : conflicts(before.output).keySet());
                if (!found.isEmpty()) {
                    result.error = "The packages were installed, but pip check reports a conflict: "
                            + String.join(" ", found.values());
                } else {
                    result.warning = "pip check already reported this before the install: " + all;
                }
            }
        }
    }

    /** The lines of {@code pip check} that name a conflict; the installed versions, which may move, are not captured. */
    private static final Pattern CONFLICT = Pattern.compile("(\\S+) \\S+ (?:(requires) (.+), which is not installed"
            + "|(has requirement) (.+), but you have .+|(is not supported) on this platform)\\.?");

    /** Each conflict line in {@code output}, by package and requirement. Anything else pip printed is not a conflict. */
    private static Map<String, String> conflicts(String output) {
        Map<String, String> found = new java.util.LinkedHashMap<>();
        output.lines().map(String::trim).forEach(line -> {
            java.util.regex.Matcher m = CONFLICT.matcher(line);
            if (m.matches()) {
                String wanted = m.group(3) != null ? m.group(3) : m.group(5) != null ? m.group(5) : "this platform";
                found.put(m.group(1) + " " + wanted, line);
            }
        });
        return found;
    }

    private static void removeLinks(Path links) throws IOException {
        for (java.io.File extracted : java.util.Objects.requireNonNullElse(links.toFile().listFiles(), new java.io.File[0])) {
            Files.deleteIfExists(extracted.toPath());
        }
        Files.deleteIfExists(links);
    }

    /** What a gateway killed during an install left in the packages folder, once over an hour old. */
    private void removeOldInstallLeftovers() {
        FileTime hourAgo = FileTime.from(Instant.now().minus(Duration.ofHours(1)));
        try (var left = Files.newDirectoryStream(packagesDir, "{links-*,pip-*.log}")) {
            for (Path path : left) {
                if (Files.getLastModifiedTime(path).compareTo(hourAgo) >= 0) {
                    continue;
                }
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    removeLinks(path);
                } else {
                    Files.delete(path);
                }
            }
        } catch (IOException e) {
            logger.warn("Could not remove an unfinished install's files in {}: {}", packagesDir, e.toString());
        }
    }

    private static List<String> bundleInstall(String python, Path links, List<String> pipPackages, String... options) {
        List<String> command = new ArrayList<>(List.of(python, "-m", "pip", "install", "--disable-pip-version-check",
                "--no-input", "--find-links", links.toString()));
        command.addAll(List.of(options));
        command.add("--");
        command.addAll(pipPackages);
        return command;
    }

    /**
     * Uninstall a pip package from EVERY installed distribution (v4.5.1). Overall
     * success is determined solely by the primary distribution; a secondary
     * distribution not having the package installed (or any other secondary
     * failure) is logged at WARN and does not fail the operation.
     *
     * @param packageName Package name
     * @return True if the PRIMARY distribution uninstall succeeded
     */
    private boolean uninstallPipPackage(String packageName) {
        // Defence in depth: same pip argument-injection class as install.
        if (!isValidPackageSpec(packageName)) {
            logger.warn("Rejected invalid pip uninstall spec: {}", packageName);
            return false;
        }
        String safeName = packageName.trim();

        List<String> pythons = getAllPythonExecutables();
        PipResult primaryResult = runPipUninstall(pythons.get(0), safeName);

        for (int i = 1; i < pythons.size(); i++) {
            String exe = pythons.get(i);
            PipResult secondaryResult = runPipUninstall(exe, safeName);
            if (secondaryResult.success) {
                logger.info("Uninstalled {} from secondary distribution: {}", safeName, exe);
            } else {
                logger.warn("Could not uninstall {} from secondary distribution {}"
                        + " (may not be installed there): {}", safeName, exe, secondaryResult.message);
            }
        }

        if (!primaryResult.success) {
            logger.error("pip uninstall failed for {} on primary distribution ({}): {}",
                    safeName, pythons.get(0), primaryResult.message);
        }
        return primaryResult.success;
    }

    /**
     * Run {@code pip uninstall -y <name>} against a single Python executable.
     *
     * @since v4.5.1
     */
    private PipResult runPipUninstall(String pythonExe, String safeName) {
        List<String> command = List.of(
                pythonExe,
                "-m", "pip", "uninstall",
                "-y",  // Don't ask for confirmation
                "--",  // end-of-options marker; pip won't parse safeName as a flag
                safeName
        );
        return executeProcess(command, pipSeconds);
    }

    /**
     * Run a pip subprocess to completion and capture the outcome. Package-private
     * (rather than {@code private}) so tests can override it in a subclass to
     * verify which distributions were targeted without actually invoking pip.
     *
     * @param command       full command line (executable + args)
     * @param timeoutSeconds how long to wait before forcibly destroying the process
     * @since v4.5.1
     */
    PipResult executeProcess(List<String> command, long timeoutSeconds) {
        Path said = null;
        Process process = null;
        try {
            // into a file, not a pipe: reading a pipe to its end waits for a hung process before any timeout starts
            said = Files.createTempFile(packagesDir, "pip-", ".log");
            process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(said.toFile()).start();

            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                return PipResult.notRun("Timed out after " + timeoutSeconds + " seconds");
            }

            String output = new String(Files.readAllBytes(said), Charset.defaultCharset()).trim();
            logger.debug("pip [{}]: {}", command.get(0), output);
            if (process.exitValue() == 0) {
                return new PipResult(true, "OK", output, true);
            }
            String msg = output.length() > 500 ? output.substring(output.length() - 500) : output;
            return new PipResult(false, msg, output, true);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PipResult.notRun("Interrupted");
        } catch (Exception e) {
            return PipResult.notRun(String.valueOf(e.getMessage()));
        } finally {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
            if (said != null) {
                try {
                    Files.deleteIfExists(said);
                } catch (IOException e) {
                    logger.debug("Removing {}: {}", said, e.toString());   // removed at a later start
                }
            }
        }
    }

    /**
     * Outcome of a single pip invocation (install or uninstall) against one Python
     * executable.
     *
     * @since v4.5.1
     */
    static final class PipResult {
        final boolean success;
        /** For a person: the end of the output, or why it did not run. */
        final String message;
        /** Everything it printed. */
        final String output;
        /** False when it timed out or could not be run, so it answered nothing. */
        final boolean ran;

        PipResult(boolean success, String message) {
            this(success, message, message, true);
        }

        PipResult(boolean success, String message, String output, boolean ran) {
            this.success = success;
            this.message = message;
            this.output = output;
            this.ran = ran;
        }

        static PipResult notRun(String why) {
            return new PipResult(false, why, "", false);
        }
    }

    /**
     * Verify a Python module can be imported.
     *
     * @param moduleName Module name to import
     * @return True if import succeeds
     */
    private boolean verifyPythonImport(String moduleName) {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    pythonExecutable,
                    "-c",
                    "import " + moduleName
            );

            Process process = pb.start();
            boolean exited = process.waitFor(5, TimeUnit.SECONDS);

            if (!exited) {
                process.destroyForcibly();
                return false;
            }

            return process.exitValue() == 0;

        } catch (Exception e) {
            logger.error("Failed to verify import: {}", moduleName, e);
            return false;
        }
    }

    /**
     * Detect platform for wheel selection.
     *
     * @return Platform string (windows-x64 or linux-x64)
     */
    private String detectPlatform() {
        String os = System.getProperty("os.name").toLowerCase();

        if (os.contains("win")) {
            return "windows-x64";
        } else if (os.contains("linux")) {
            return "linux-x64";
        } else {
            logger.warn("Unsupported platform: {}, defaulting to linux-x64", os);
            return "linux-x64";
        }
    }

    /**
     * Get installation status summary.
     *
     * @return Status map
     */
    public Map<String, Object> getStatus() {
        Map<String, Object> status = new HashMap<>();

        status.put("platform", detectPlatform());
        status.put("pythonExecutable", pythonExecutable);
        status.put("packagesDir", packagesDir.toString());
        status.put("catalogSize", packageCatalog.size());
        status.put("installedCount", installedPackages.size());
        status.put("installedPackages", new ArrayList<>(installedPackages));

        return status;
    }

    // Inner classes

    /**
     * Package metadata from packages.json.
     */
    public static class PackageInfo {
        public String version;
        public String description;
        public double sizeMb;
        public List<String> wheels;
        public List<String> pipPackages;
        public String importName;
        public List<String> requiredFor;

        public PackageInfo() {
            this.wheels = new ArrayList<>();
            this.pipPackages = new ArrayList<>();
            this.requiredFor = new ArrayList<>();
        }
    }

    /**
     * Installation result.
     */
    public static class InstallResult {
        public final boolean success;
        public final String message;
        public final List<String> installedWheels;

        public InstallResult(boolean success, String message, List<String> installedWheels) {
            this.success = success;
            this.message = message;
            this.installedWheels = installedWheels;
        }

        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("success", success);
            json.addProperty("message", message);
            json.add("installedWheels", GSON.toJsonTree(installedWheels));
            return json;
        }
    }
}
