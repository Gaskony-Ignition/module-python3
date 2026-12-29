package com.gaskony.python3.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests for the pip argument-injection guard.
 *
 * <p>{@code Python3PackageManager.isValidPackageSpec} must:</p>
 * <ul>
 *   <li>Reject specs starting with {@code -} (option-injection vector,
 *       e.g. {@code --index-url=http://attacker/}, {@code -r requirements.txt}).</li>
 *   <li>Reject specs containing shell metacharacters / path traversal /
 *       whitespace (defence in depth — even though ProcessBuilder doesn't shell-escape).</li>
 *   <li>Accept normal PEP 503 distribution names with optional version specifiers.</li>
 * </ul>
 */
class Python3PackageManagerTest {

    /**
     * Specs that MUST be rejected. These are the exact attack strings called out
     * in the remediation plan and the {@code xc-security.md} report:
     * pip option injection, shell metacharacters, path traversal.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "-r requirements.txt",
            "--index-url=http://attacker/",
            "--index-url http://attacker/",
            "--extra-index-url=http://attacker/",
            "-i http://attacker/",
            "pkg; rm -rf /",
            "pkg && rm -rf /",
            "pkg || curl evil",
            "pkg`whoami`",
            "pkg$(id)",
            "../../../etc/passwd",
            "/etc/passwd",
            "git+https://attacker/evil.git",
            "https://attacker/evil.whl",
            "file:///etc/passwd",
            "pkg with space",
            "pkg\nrm -rf /",
            "",
            "  ",
            "-",
            "--",
            "--user"
    })
    void rejectsMaliciousSpecs(String spec) {
        assertThat(Python3PackageManager.isValidPackageSpec(spec))
                .as("spec %s must be rejected", spec)
                .isFalse();
    }

    /**
     * Specs that MUST be accepted. These match the PEP 503 distribution name with
     * optional version specifier — the only forms the install/uninstall endpoints
     * are intended to support.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "requests",
            "requests==2.31.0",
            "numpy>=1.0",
            "Django",
            "django",
            "Flask>=2.0.0",
            "scipy<=1.11.0",
            "pyyaml!=6.0.1",
            "package~=1.4.2",
            "pkg.with.dots",
            "pkg-with-dashes",
            "pkg_with_underscores",
            "a",
            "a1",
            "1package",  // PEP 503 allows leading digit
            "pkg==1.0.0+local",
            "pkg==1.0.0!1"
    })
    void acceptsValidSpecs(String spec) {
        assertThat(Python3PackageManager.isValidPackageSpec(spec))
                .as("spec %s must be accepted", spec)
                .isTrue();
    }

    @Test
    void rejectsNullSpec() {
        assertThat(Python3PackageManager.isValidPackageSpec(null)).isFalse();
    }

    // ===== v4.3.6: bundled-wheel resolution (workflow-8 defect) =====
    //
    // packages.json's wheel filenames had drifted from the actually bundled
    // files (and contained literal "{platform}" placeholders), so installs
    // failed with "Wheel not found in resources". Resolution now scans the
    // bundled directory and matches by PEP 503-normalised distribution name.

    @Test
    void findBundledWheel_matchesNormalisedNames() {
        java.util.List<String> bundled = java.util.List.of(
            "charset_normalizer-3.4.4-cp311-cp311-manylinux2014_x86_64.whl",
            "python_dateutil-2.9.0.post0-py2.py3-none-any.whl",
            "requests-2.32.5-py3-none-any.whl");
        assertThat(Python3PackageManager.findBundledWheel(bundled, "requests"))
            .isEqualTo("requests-2.32.5-py3-none-any.whl");
        assertThat(Python3PackageManager.findBundledWheel(bundled, "python-dateutil"))
            .isEqualTo("python_dateutil-2.9.0.post0-py2.py3-none-any.whl");
        assertThat(Python3PackageManager.findBundledWheel(bundled, "charset-normalizer"))
            .isEqualTo("charset_normalizer-3.4.4-cp311-cp311-manylinux2014_x86_64.whl");
        assertThat(Python3PackageManager.findBundledWheel(bundled, "numpy")).isNull();
    }

    /** The size served is what the module carries for this platform; these tests run on Linux x64. */
    @Test
    void theCatalogueSizesAreThoseOfTheBundledWheels(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp)
            throws Exception {
        // the Python the compiled wheels are built for, whichever one this machine has
        var manager = managerFor(tmp, "linux-x86_64 cp311-cp311");
        java.util.Map<String, Long> bytes = new java.util.HashMap<>();
        try (var wheels = java.nio.file.Files.list(
                java.nio.file.Path.of("src/main/resources/python-packages/linux-x64"))) {
            for (java.nio.file.Path wheel : (Iterable<java.nio.file.Path>) wheels::iterator) {
                String name = wheel.getFileName().toString().split("-")[0].toLowerCase();
                bytes.put(name, java.nio.file.Files.size(wheel));
            }
        }
        var catalogue = manager.getPackageCatalog();
        assertThat(catalogue).containsKeys("jedi", "web", "datascience");
        for (var bundle : catalogue.values()) {
            long total = bundle.pipPackages.stream()
                    .mapToLong(p -> bytes.getOrDefault(p.replace('-', '_'), 0L)).sum();
            assertThat(total).isPositive();
            assertThat(bundle.sizeMb).isEqualTo(Math.round(total * 10 / 1048576.0) / 10.0);
        }
    }

    @Test
    void aBundleWhoseSizeCannotBeReadStaysInTheCatalogueWithNone(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) {
        var catalogue = new Python3PackageManager(tmp, "python3") {
            @Override
            java.net.URL bundledWheel(String platform, String wheel) {
                return wheel.startsWith("jedi") ? null : super.bundledWheel(platform, wheel);
            }
        }.getPackageCatalog();
        assertThat(catalogue).containsKeys("jedi", "web", "datascience");
        assertThat(catalogue.get("jedi").sizeMb).isZero();
        assertThat(catalogue.get("web").sizeMb).isPositive();
    }

    /** Only an x86-64 Windows or Linux Python takes the compiled wheels: not ARM, and not macOS. */
    @Test
    void onlyAnX64PythonOfTheSameSystemTakesTheCompiledWheels() {
        java.util.List<String> wheels = java.util.List.of("idna-3.20-py3-none-any.whl",
                "charset_normalizer-3.5.3-cp311-cp311-manylinux2014_x86_64.whl");
        assertThat(Python3PackageManager.forInterpreter(wheels, "linux-x86_64 cp311-cp311")).isEqualTo(wheels);
        java.util.List<String> windows = java.util.List.of(wheels.get(0),
                "charset_normalizer-3.5.3-cp311-cp311-win_amd64.whl");
        assertThat(Python3PackageManager.forInterpreter(windows, "win-amd64 cp311-cp311")).isEqualTo(windows);
        for (String other : java.util.List.of("linux-aarch64", "macosx-14.0-arm64", "macosx-10.9-x86_64", "win-amd64")) {
            assertThat(Python3PackageManager.forInterpreter(wheels, other + " cp311-cp311")).as(other)
                    .containsExactly(wheels.get(0));
        }
        assertThat(Python3PackageManager.forInterpreter(windows, "win-arm64 cp311-cp311")).containsExactly(wheels.get(0));
        // a Python that could not be asked: the wheels that run anywhere
        assertThat(Python3PackageManager.forInterpreter(wheels, "")).containsExactly(wheels.get(0));
    }

    /** A compiled wheel needs the Python and ABI it was built for; a pure one runs on any. */
    @Test
    void aCompiledWheelNeedsItsOwnPythonVersionAndAbi() {
        java.util.List<String> wheels = java.util.List.of("idna-3.20-py3-none-any.whl",
                "charset_normalizer-3.5.3-cp311-cp311-manylinux2014_x86_64.whl");
        assertThat(Python3PackageManager.forInterpreter(wheels, "linux-x86_64 cp311-cp311")).isEqualTo(wheels);
        // another version, a free-threaded build of the same one, another implementation
        for (String tags : java.util.List.of("cp312-cp312", "cp311-cp311t", "cp31-cp31", "pypy311-pypy311")) {
            assertThat(Python3PackageManager.forInterpreter(wheels, "linux-x86_64 " + tags)).as(tags)
                    .containsExactly(wheels.get(0));
        }
    }

    /** The question asked of a real Python: a mistake in it would quietly leave every compiled wheel out. */
    @Test
    void aRealPythonSaysWhatItWasBuiltFor(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        Process version = new ProcessBuilder("python3", "-c", "import sys; print('cp%d%d' % sys.version_info[:2])").start();
        String tag = new String(version.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
        assertThat(new Python3PackageManager(tmp, "python3").pythonBuild()).isEqualTo("linux-x86_64 " + tag + "-" + tag);
    }

    /** A manager whose Python says it was built for {@code build}. */
    private static Python3PackageManager managerFor(java.nio.file.Path tmp, String build) throws Exception {
        java.nio.file.Path python = tmp.resolve("python");
        java.nio.file.Files.writeString(python, "#!/bin/sh\necho " + build + "\n");
        assertThat(python.toFile().setExecutable(true)).isTrue();
        return new Python3PackageManager(tmp.resolve("data"), python.toString());
    }

    /** In the module the wheels are entries of a jar. */
    @Test
    void theSizeOfAResourceInAJarIsItsOwn(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        java.nio.file.Path jar = tmp.resolve("a.jar");
        try (var out = new java.util.jar.JarOutputStream(java.nio.file.Files.newOutputStream(jar))) {
            out.putNextEntry(new java.util.jar.JarEntry("wheel"));
            out.write(new byte[1234]);
        }
        assertThat(Python3PackageManager.resourceSize(
                java.net.URI.create("jar:" + jar.toUri() + "!/wheel").toURL())).isEqualTo(1234);
    }

    @Test
    void everyCatalogueBundleResolvesAllPipPackagesOnLinux() throws Exception {
        // On linux-x64 every pip package in every catalogue bundle must either
        // resolve to a bundled wheel or be a known PyPI-fallback (binary wheels
        // deliberately not shipped for size). Guards against future drift
        // between packages.json and the bundled resources.
        java.util.Set<String> pypiFallbacks = java.util.Set.of(
            "numpy", "pandas", "matplotlib", "contourpy", "kiwisolver", "pillow");

        java.nio.file.Path tmp = java.nio.file.Files.createTempDirectory("pkgmgr-test");
        try {
            Python3PackageManager mgr = new Python3PackageManager(tmp, "python3");
            java.util.List<String> bundled = mgr.listBundledWheels("linux-x64");
            assertThat(bundled).isNotEmpty();

            for (var entry : mgr.getPackageCatalog().entrySet()) {
                for (String pipName : entry.getValue().pipPackages) {
                    String wheel = Python3PackageManager.findBundledWheel(bundled, pipName);
                    if (wheel == null) {
                        assertThat(pypiFallbacks)
                            .as("'%s' (bundle '%s') is neither bundled for linux-x64 nor a"
                                + " declared PyPI fallback — packages.json and the bundled"
                                + " wheels have drifted again", pipName, entry.getKey())
                            .contains(pipName);
                    }
                }
            }
        } finally {
            try (var stream = java.nio.file.Files.walk(tmp)) {
                stream.sorted(java.util.Comparator.reverseOrder())
                      .forEach(p -> p.toFile().delete());
            }
        }
    }
}
