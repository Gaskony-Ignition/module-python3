package com.gaskony.python3.designer;

import com.gaskony.python3.ApiEndpoints;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The compiled classes hold the sources' non-ASCII literals as written. A compile that read the sources in
 * the host's default charset (no UTF-8 locale, LC_ALL=C) turns each such byte into U+FFFD: the console's
 * run header then starts with three replacement characters instead of U+25B6. Bytes only here, no
 * non-ASCII in this file, so a test compiled the same wrong way still checks the right thing.
 */
class SourceEncodingTest {

    /** U+FFFD in the class file's modified UTF-8; no source in the module contains it. */
    private static final byte[] REPLACEMENT = {(byte) 0xEF, (byte) 0xBF, (byte) 0xBD};
    /** "\u25B6 run #", the Script Console's run header, in UTF-8. */
    private static final byte[] RUN_HEADER = {(byte) 0xE2, (byte) 0x96, (byte) 0xB6, ' ', 'r', 'u', 'n', ' ', '#'};

    private static Path classesOf(Class<?> c) throws URISyntaxException {
        return Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    /** Every class file's bytes under a classes folder or in a jar (common reaches the tests as either). */
    private static List<Entry> classFiles(Path root) throws IOException {
        List<Entry> out = new ArrayList<>();
        if (Files.isDirectory(root)) {
            try (Stream<Path> s = Files.walk(root)) {
                for (Path p : s.filter(f -> f.toString().endsWith(".class")).toList()) {
                    out.add(new Entry(root.relativize(p).toString(), Files.readAllBytes(p)));
                }
            }
        } else {
            try (ZipFile z = new ZipFile(root.toFile())) {
                for (ZipEntry e : z.stream().filter(e -> e.getName().endsWith(".class")).toList()) {
                    out.add(new Entry(e.getName(), z.getInputStream(e).readAllBytes()));
                }
            }
        }
        assertThat(out).as("class files under " + root).isNotEmpty();
        return out;
    }

    private record Entry(String name, byte[] bytes) { }

    private static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    @Test
    void theConsoleRunHeaderKeepsItsPlayMark() throws Exception {
        boolean found = false;
        for (Entry e : classFiles(classesOf(Python3ScriptConsole.class))) {
            if (e.name().contains("Python3ScriptConsole") && contains(e.bytes(), RUN_HEADER)) {
                found = true;
            }
        }
        assertThat(found).as("a Python3ScriptConsole class holds the UTF-8 bytes e2 96 b6 of \"\\u25B6 run #\"").isTrue();
    }

    @Test
    void noDesignerOrCommonClassHoldsAReplacementCharacter() throws Exception {
        List<String> bad = new ArrayList<>();
        for (Path root : List.of(classesOf(Python3ScriptConsole.class), classesOf(ApiEndpoints.class))) {
            for (Entry e : classFiles(root)) {
                if (contains(e.bytes(), REPLACEMENT)) {
                    bad.add(e.name());
                }
            }
        }
        assertThat(bad).as("classes compiled with U+FFFD in place of a non-ASCII literal").isEmpty();
    }
}
