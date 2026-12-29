package com.gaskony.python3.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A bundle install: which wheels each Python is offered, and what pip is asked. The first tests record the calls a fake
 * Python would get; the last three run a real pip in a virtual environment, on wheels made here, with a folder standing in
 * for PyPI.
 */
class PackageBundleInstallTest {

    @TempDir Path tmp;

    /** One {@code pip install} as the recording pip saw it. */
    private record Pip(String python, boolean offline, List<String> wheels, List<String> names) {
    }

    private Path fakePython(String name, String build) throws IOException {
        Path python = tmp.resolve(name);
        Files.writeString(python, "#!/bin/sh\necho " + build + "\n");
        assertThat(python.toFile().setExecutable(true)).isTrue();
        return python;
    }

    /** A manager whose pip is recorded; an install that needs PyPI, or runs on {@code failing}'s Python, fails. */
    private Python3PackageManager recording(List<Pip> calls, String failing, Path... pythons) {
        List<String> all = new ArrayList<>();
        for (Path p : pythons) {
            all.add(p.toString());
        }
        return new Python3PackageManager(tmp.resolve("data"), all.get(0), () -> all) {
            @Override
            PipResult executeProcess(List<String> command, long timeoutSeconds) {
                if (!command.contains("install")) {
                    return new PipResult(true, "OK");
                }
                String python = Path.of(command.get(0)).getFileName().toString();
                boolean offline = command.contains("--no-index");
                String[] links = Path.of(command.get(command.indexOf("--find-links") + 1)).toFile().list();
                List<String> names = command.subList(command.indexOf("--") + 1, command.size());
                calls.add(new Pip(python, offline, List.of(links), List.copyOf(names)));
                boolean fails = failing != null && (python.equals(failing) || failing.equals("no network") && !offline);
                return new PipResult(!fails, fails ? "no network" : "OK");
            }
        };
    }

    @Test
    void theBundledVersionInstallsFromItsWheelsAloneInOnePipCall() throws Exception {
        List<Pip> calls = new ArrayList<>();
        var manager = recording(calls, null, fakePython("py311", "linux-x86_64 cp311-cp311"));
        var result = manager.installPackage("web");
        assertThat(result.success).as(result.message).isTrue();
        assertThat(calls).singleElement().satisfies(call -> {
            assertThat(call.offline()).isTrue();
            assertThat(call.wheels()).hasSize(5).anyMatch(w -> w.contains("-cp311-cp311-"));
            assertThat(call.names()).containsExactlyElementsOf(manager.getPackageCatalog().get("web").pipPackages);
        });
    }

    @Test
    void anotherPythonVersionIsOfferedOnlyThePureWheelsAndAllOfPyPI() throws Exception {
        List<Pip> calls = new ArrayList<>();
        var result = recording(calls, null, fakePython("py312", "linux-x86_64 cp312-cp312")).installPackage("web");
        assertThat(result.success).as(result.message).isTrue();
        assertThat(calls).singleElement().satisfies(call -> {
            assertThat(call.offline()).isFalse();
            assertThat(call.wheels()).hasSize(4).allMatch(w -> w.endsWith("-any.whl"));
            assertThat(call.names()).contains("charset-normalizer");
        });
    }

    @Test
    void eachPythonIsOfferedTheWheelsItCanUse() throws Exception {
        List<Pip> calls = new ArrayList<>();
        var result = recording(calls, null, fakePython("py311", "linux-x86_64 cp311-cp311"),
                fakePython("arm", "linux-aarch64 cp311-cp311")).installPackage("web");
        assertThat(result.success).as(result.message).isTrue();
        assertThat(result.message).contains("into 2 of 2 Python(s)");
        assertThat(calls).extracting(Pip::python).containsExactly("py311", "arm");
        assertThat(calls.get(0).wheels()).hasSize(5);
        assertThat(calls.get(1).wheels()).hasSize(4).allMatch(w -> w.endsWith("-any.whl"));
        assertThat(calls.get(1).offline()).isFalse();
    }

    @Test
    void aSecondPythonThatFailsIsNamedAndTheBundleStillInstalled() throws Exception {
        List<Pip> calls = new ArrayList<>();
        var manager = recording(calls, "py312", fakePython("py311", "linux-x86_64 cp311-cp311"),
                fakePython("py312", "linux-x86_64 cp312-cp312"));
        var result = manager.installPackage("web");
        assertThat(result.success).as(result.message).isTrue();
        assertThat(result.message).contains("into 1 of 2 Python(s)").contains("could NOT be installed into").contains("py312");
        assertThat(manager.isInstalled("web")).isTrue();
    }

    @Test
    void anInstallThatNeedsPyPIWithNoNetworkSaysWhyAndRecordsNothing() throws Exception {
        List<Pip> calls = new ArrayList<>();
        var manager = recording(calls, "no network", fakePython("py312", "linux-x86_64 cp312-cp312"));
        var result = manager.installPackage("web");
        assertThat(result.success).isFalse();
        assertThat(result.message).contains("'charset-normalizer' is not bundled for this Python").contains("cp312")
                .contains("PyPI install failed");
        assertThat(manager.getInstalledPackages()).isEmpty();
    }

    // ===== a real pip, in a virtual environment =====

    /** A wheel holding one empty module, with at most one requirement. */
    private static Path wheel(Path folder, String name, String version, String requires) throws IOException {
        Path file = folder.resolve(name + "-" + version + "-py3-none-any.whl");
        String info = name + "-" + version + ".dist-info/";
        String[][] entries = {
            {name + ".py", ""},
            {info + "METADATA", "Metadata-Version: 2.1\nName: " + name + "\nVersion: " + version + "\n"
                    + (requires == null ? "" : "Requires-Dist: " + requires + "\n")},
            {info + "WHEEL", "Wheel-Version: 1.0\nGenerator: test\nRoot-Is-Purelib: true\nTag: py3-none-any\n"},
            {info + "RECORD", name + ".py,,\n" + info + "METADATA,,\n" + info + "WHEEL,,\n" + info + "RECORD,,\n"},
        };
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (String[] entry : entries) {
                zip.putNextEntry(new ZipEntry(entry[0]));
                zip.write(entry[1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return file;
    }

    private static String run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String said = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(said).isZero();
        return said;
    }

    private String venv() throws Exception {
        run("python3", "-m", "venv", tmp.resolve("venv").toString());
        return tmp.resolve("venv").resolve("bin").resolve("python3").toString();
    }

    /** The web bundle made of {@code pipPackages}, with {@code bundled} as its wheels and {@code index} as PyPI. */
    private Python3PackageManager real(String python, List<Path> bundled, Path index, String... pipPackages) {
        Python3PackageManager manager = new Python3PackageManager(tmp.resolve("data"), python) {
            @Override
            List<String> listBundledWheels(String platform) {
                return bundled.stream().map(w -> w.getFileName().toString()).toList();
            }

            @Override
            java.net.URL bundledWheel(String platform, String wheel) {
                try {
                    return bundled.stream().filter(w -> w.getFileName().toString().equals(wheel)).findFirst()
                            .orElseThrow().toUri().toURL();
                } catch (java.net.MalformedURLException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }

            @Override
            PipResult executeProcess(List<String> command, long timeoutSeconds) {
                List<String> real = new ArrayList<>(command);
                if (real.contains("install") && !real.contains("--no-index")) {
                    real.addAll(real.indexOf("--"), List.of("--no-index", "--find-links", index.toString()));
                }
                return super.executeProcess(real, timeoutSeconds);
            }
        };
        manager.getPackageCatalog().get("web").pipPackages = List.of(pipPackages);
        return manager;
    }

    private static String installed(String python) throws Exception {
        return run(python, "-m", "pip", "list", "--format=freeze", "--disable-pip-version-check");
    }

    /** A package from PyPI that needs a newer dependency than the bundled one: the dependency is not put back. */
    @Test
    void aBundledWheelNeverDowngradesWhatAPackageFromPyPINeeds() throws Exception {
        Path bundle = Files.createDirectory(tmp.resolve("bundle"));
        Path index = Files.createDirectory(tmp.resolve("index"));
        Path old = wheel(bundle, "zdep", "1.0", null);
        wheel(index, "zdep", "2.0", null);
        wheel(index, "zbig", "1.0", "zdep>=2.0");
        String python = venv();

        var result = real(python, List.of(old), index, "zbig", "zdep").installPackage("web");

        assertThat(result.success).as(result.message).isTrue();
        assertThat(installed(python)).contains("zbig==1.0").contains("zdep==2.0");
        run(python, "-m", "pip", "check", "--disable-pip-version-check");
    }

    /** pip installs over what another package needs, and only says so: the install fails with what pip check says. */
    @Test
    void aConflictPipCheckFindsFailsTheInstall() throws Exception {
        Path bundle = Files.createDirectory(tmp.resolve("bundle"));
        Path other = Files.createDirectory(tmp.resolve("other"));
        String python = venv();
        run(python, "-m", "pip", "install", "--no-index", wheel(other, "zdep", "1.0", null).toString(),
                wheel(other, "zold", "1.0", "zdep<2").toString());
        wheel(other, "zdep", "2.0", null);

        var manager = real(python, List.of(wheel(bundle, "znew", "1.0", "zdep>=2")), other, "znew");
        var result = manager.installPackage("web");

        assertThat(result.success).isFalse();
        assertThat(result.message).contains("pip check reports a conflict").contains("zold");
        assertThat(manager.getInstalledPackages()).containsExactly("znew");
        assertThat(manager.isInstalled("web")).isFalse();
    }

    /**
     * What was broken before is not this install's doing, however much pip check says about it: here more than the message
     * kept for a person, and the install takes one line off the end of it.
     */
    @Test
    void aConflictThatWasThereBeforeIsAWarning() throws Exception {
        Path bundle = Files.createDirectory(tmp.resolve("bundle"));
        Path other = Files.createDirectory(tmp.resolve("other"));
        String python = venv();
        List<String> broken = new ArrayList<>(List.of(python, "-m", "pip", "install", "--no-index", "--no-deps"));
        for (int i = 10; i < 30; i++) {
            broken.add(wheel(other, "zold" + i, "1.0", "zmissing" + i).toString());
        }
        run(broken.toArray(String[]::new));

        var manager = real(python, List.of(wheel(bundle, "zmissing29", "1.0", null)), other, "zmissing29");
        var result = manager.installPackage("web");

        assertThat(result.success).as(result.message).isTrue();
        assertThat(result.message).contains("Warning").contains("already reported this before")
                .contains("zmissing10").contains("zmissing28");
        assertThat(manager.isInstalled("web")).isTrue();
    }

    @Test
    void aPackageAlreadyThereIsLeftAlone() throws Exception {
        Path bundle = Files.createDirectory(tmp.resolve("bundle"));
        Path other = Files.createDirectory(tmp.resolve("other"));
        String python = venv();
        run(python, "-m", "pip", "install", "--no-index", wheel(other, "zdep", "1.0", null).toString());
        wheel(other, "zdep", "3.0", null);

        var result = real(python, List.of(wheel(bundle, "zdep", "2.0", null)), other, "zdep").installPackage("web");

        assertThat(result.success).as(result.message).isTrue();
        assertThat(installed(python)).contains("zdep==1.0");
    }

    @Test
    void aPipCheckThatCannotBeRunIsNotCalledAConflict() throws Exception {
        String python = fakePython("py311", "linux-x86_64 cp311-cp311").toString();
        var manager = new Python3PackageManager(tmp.resolve("data"), python) {
            @Override
            PipResult executeProcess(List<String> command, long timeoutSeconds) {
                return command.contains("check") ? PipResult.notRun("Timed out after 60 seconds") : new PipResult(true, "OK");
            }
        };
        var result = manager.installPackage("web");
        assertThat(result.success).as(result.message).isTrue();
        assertThat(result.message).contains("pip check could not be run").contains("Timed out after 60 seconds")
                .doesNotContain("conflict:");
    }

    /** A manager whose pip takes {@code seconds} for every install and uninstall, and records the limit each was given. */
    private Python3PackageManager slow(long seconds, List<Long> limits) throws IOException {
        return new Python3PackageManager(tmp.resolve("data"), fakePython("py311", "linux-x86_64 cp311-cp311").toString()) {
            @Override
            PipResult executeProcess(List<String> command, long timeoutSeconds) {
                if (command.contains("check")) {
                    return new PipResult(true, "OK");
                }
                limits.add(timeoutSeconds);
                return timeoutSeconds < seconds ? PipResult.notRun("Timed out") : new PipResult(true, "OK");
            }
        };
    }

    @Test
    void aPipRunOfMinutesIsNotCutShort() throws Exception {
        List<Long> limits = new ArrayList<>();
        var manager = slow(300, limits);
        assertThat(manager.installPackage("web").success).as("a bundle").isTrue();
        assertThat(manager.pipInstallFromPyPI("zbig").success).as("one package from PyPI").isTrue();
        assertThat(manager.pipUninstall("zbig")).as("an uninstall").isTrue();
        assertThat(limits).hasSize(3).containsOnly(600L);
    }

    @Test
    void theTimeLimitCanBeSet() throws Exception {
        List<Long> limits = new ArrayList<>();
        System.setProperty("ignition.python3.pip.timeout.seconds", "1800");
        try {
            assertThat(slow(1500, limits).pipInstallFromPyPI("zbig").success).isTrue();
        } finally {
            System.clearProperty("ignition.python3.pip.timeout.seconds");
        }
        assertThat(limits).containsExactly(1800L);
    }

    @Test
    void aTimeLimitBelowOneSecondIsTheDefault() throws Exception {
        List<Long> limits = new ArrayList<>();
        try {
            for (String set : new String[] {"0", "-5"}) {
                System.setProperty("ignition.python3.pip.timeout.seconds", set);
                assertThat(slow(300, limits).pipInstallFromPyPI("zbig").success).as(set).isTrue();
            }
        } finally {
            System.clearProperty("ignition.python3.pip.timeout.seconds");
        }
        assertThat(limits).containsExactly(600L, 600L);
    }

    /** A manager whose {@code pip check} fails saying {@code before}, then {@code after}, and whose installs work. */
    private Python3PackageManager checking(String before, String after) throws IOException {
        java.util.Deque<String> said = new java.util.ArrayDeque<>(List.of(before, after));
        return new Python3PackageManager(tmp.resolve("data"), fakePython("py311", "linux-x86_64 cp311-cp311").toString()) {
            @Override
            PipResult executeProcess(List<String> command, long timeoutSeconds) {
                if (!command.contains("check")) {
                    return new PipResult(true, "OK");
                }
                String output = said.remove();
                return output.isEmpty() ? new PipResult(true, "OK") : new PipResult(false, output);
            }
        };
    }

    @Test
    void aConflictWhoseInstalledVersionsMovedIsNotNew() throws Exception {
        var result = checking("old 1.0 has requirement dep<2, but you have dep 2.0.\nnee 1.0 requires gone, which is not installed.",
                "old 1.1 has requirement dep<2, but you have dep 3.0.\nnee 2.0 requires gone, which is not installed.")
                .installPackage("web");
        assertThat(result.success).as(result.message).isTrue();
        assertThat(result.message).contains("already reported this before");
    }

    @Test
    void whatPipPrintsThatIsNotAConflictDoesNotFailTheInstall() throws Exception {
        var result = checking("", "WARNING: Ignoring invalid distribution ~ip\nTraceback (most recent call last):\nValueError: x")
                .installPackage("web");
        assertThat(result.success).as(result.message).isTrue();
        assertThat(result.message).contains("conflicts were not checked").contains("ValueError");
    }

    @Test
    void aWarningBesideARealConflictIsNotPartOfIt() throws Exception {
        var result = checking("", "WARNING: Ignoring invalid distribution ~ip\nold 1.0 requires gone, which is not installed.")
                .installPackage("web");
        assertThat(result.success).isFalse();
        assertThat(result.message).contains("old 1.0 requires gone").doesNotContain("invalid distribution");
    }

    /** The timeout runs while the process does, and everything it printed is kept for the comparison. */
    @Test
    void aProcessThatHangsIsStoppedAtItsTimeout() {
        var manager = new Python3PackageManager(tmp.resolve("data"), "python3");
        long start = System.nanoTime();
        var hung = manager.executeProcess(List.of("sh", "-c", "echo waiting; sleep 40"), 1);
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - start).toSeconds()).isLessThan(20);
        assertThat(hung.ran).isFalse();
        assertThat(hung.message).isEqualTo("Timed out after 1 seconds");

        var longRun = manager.executeProcess(List.of("sh", "-c", "yes line | head -n 400; exit 1"), 10);
        assertThat(longRun.ran).isTrue();
        assertThat(longRun.output.lines()).hasSize(400);
        assertThat(longRun.message).hasSizeLessThanOrEqualTo(500);
    }

    @Test
    void aStartRemovesWhatAKilledInstallLeft() throws Exception {
        Path packages = Files.createDirectories(tmp.resolve("data").resolve("packages"));
        Path old = Files.createDirectory(packages.resolve("links-1"));
        Files.writeString(old.resolve("a.whl"), "x");
        Path log = Files.writeString(packages.resolve("pip-1.log"), "x");
        Path fresh = Files.createDirectory(packages.resolve("links-2"));
        var twoHoursAgo = java.nio.file.attribute.FileTime.from(java.time.Instant.now().minusSeconds(7200));
        Files.setLastModifiedTime(old, twoHoursAgo);
        Files.setLastModifiedTime(log, twoHoursAgo);

        new Python3PackageManager(tmp.resolve("data"), "python3");

        assertThat(old).doesNotExist();
        assertThat(log).doesNotExist();
        assertThat(fresh).exists();
    }

    @Test
    void uninstallingABundleDropsWhatAFailedAttemptRecorded() throws Exception {
        Path bundle = Files.createDirectory(tmp.resolve("bundle"));
        Path other = Files.createDirectory(tmp.resolve("other"));
        String python = venv();
        run(python, "-m", "pip", "install", "--no-index", wheel(other, "zdep", "1.0", null).toString(),
                wheel(other, "zold", "1.0", "zdep<2").toString());
        wheel(other, "zdep", "2.0", null);
        var manager = real(python, List.of(wheel(bundle, "znew", "1.0", "zdep>=2")), other, "znew");
        assertThat(manager.installPackage("web").success).isFalse();

        run(python, "-m", "pip", "uninstall", "-y", "zold");
        assertThat(manager.installPackage("web").success).isTrue();
        assertThat(manager.uninstallPackage("web")).isTrue();

        assertThat(manager.getInstalledPackages()).isEmpty();
        assertThat(installed(python)).doesNotContain("znew");
    }
}
