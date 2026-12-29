package com.gaskony.python3.gateway;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A case-only rename on a case-insensitive file system (Jimfs with Windows rules) goes through a temporary name, both when
 * it is made and when a failed save gives it back.
 */
class CaseRenameUndoTest {

    /** GAS-639: Windows paths compare ignoring case, which must not skip the rename that differs in nothing else. */
    @Test
    void aCaseOnlyRenameRenamesTheFilesUnderWindowsPaths() throws Exception {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.windows())) {
            Path scripts = Files.createDirectories(fs.getPath("C:\\data\\python3-integration\\scripts"));
            Python3ScriptRepository repo = new Python3ScriptRepository(scripts.getParent());
            try {
                repo.saveScript("report", "result='old'", "", "me", "", "1.0", "");
                int[] moves = new int[1];
                repo.setSaveStepHookForTesting(step -> {
                    if (step.equals("case-halfway")) {
                        moves[0]++;
                    }
                });
                repo.saveScript("Report", "result='new'", "", "me", "", "2.0", "", "report");
                assertThat(moves[0]).as("both files renamed, through a temporary name").isEqualTo(2);
                try (var list = Files.list(scripts)) {
                    assertThat(list.map(p -> p.getFileName().toString()).collect(Collectors.toList()))
                            .containsExactlyInAnyOrder("Report.py", "Report.meta.json");
                }
            } finally {
                repo.close();
            }
        }
    }

    /** GAS-639: an undo that stops between its two moves says the name the file has, not the one it was leaving. */
    @Test
    void anUndoStoppedPartwayNamesTheTemporaryFile() throws Exception {
        // lookups ignore case and paths compare by their exact spelling (Jimfs' Windows paths compare ignoring case, which
        // the JDK's do too, but then a case-only move is skipped before it starts)
        Configuration ignoringCase = Configuration.osX().toBuilder()
                .setAttributeViews("basic").build();
        try (FileSystem fs = Jimfs.newFileSystem(ignoringCase)) {
            Path scripts = Files.createDirectories(fs.getPath("/data/python3-integration/scripts"));
            Python3ScriptRepository repo = new Python3ScriptRepository(scripts.getParent());
            try {
                repo.saveScript("report", "result='old'", "", "me", "", "1.0", "");
                boolean[] failed = new boolean[1];
                boolean[] stopped = new boolean[1];
                repo.setSaveStepHookForTesting(step -> {
                    if (step.equals("py")) {
                        failed[0] = true;
                        throw new IllegalStateException("the save failed here");
                    }
                    if (failed[0] && !stopped[0] && step.equals("case-halfway")) {
                        stopped[0] = true;
                        throw new UncheckedIOException(new IOException("injected between the moves"));
                    }
                });
                assertThatThrownBy(() -> repo.saveScript("Report", "result='new'", "", "me", "", "2.0", "", "report"))
                        .hasMessageContaining("the save failed here")
                        .hasMessageEndingWith("The case change was not all undone: Report.meta.json.renaming was not renamed"
                                + " back to report.meta.json.");
                try (var list = Files.list(scripts)) {
                    assertThat(list.map(p -> p.getFileName().toString()).sorted().collect(Collectors.toList()))
                            .contains("Report.meta.json.renaming", "report.py");
                }
            } finally {
                repo.close();
            }
        }
    }
}
