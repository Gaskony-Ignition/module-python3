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

        var manager = real(python, List.of(wheel(bundle, "zdep", "2.0", null)), other, "zdep");
        var result = manager.installPackage("web");

        assertThat(result.success).isFalse();
        assertThat(result.message).contains("pip check reports a conflict").contains("zold");
        assertThat(manager.getInstalledPackages()).containsExactly("zdep");
        assertThat(manager.isInstalled("web")).isFalse();
    }

    @Test
    void uninstallingABundleDropsWhatAFailedAttemptRecorded() throws Exception {
        Path bundle = Files.createDirectory(tmp.resolve("bundle"));
        Path other = Files.createDirectory(tmp.resolve("other"));
        String python = venv();
        run(python, "-m", "pip", "install", "--no-index", wheel(other, "zdep", "1.0", null).toString(),
                wheel(other, "zold", "1.0", "zdep<2").toString());
        var manager = real(python, List.of(wheel(bundle, "zdep", "2.0", null)), other, "zdep");
        assertThat(manager.installPackage("web").success).isFalse();

        run(python, "-m", "pip", "uninstall", "-y", "zold");
        assertThat(manager.installPackage("web").success).isTrue();
        assertThat(manager.uninstallPackage("web")).isTrue();

        assertThat(manager.getInstalledPackages()).isEmpty();
        assertThat(installed(python)).doesNotContain("zdep");
    }
}
