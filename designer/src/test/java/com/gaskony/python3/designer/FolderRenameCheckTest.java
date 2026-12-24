package com.gaskony.python3.designer;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A folder rename is refused whole, before anything moves, when a script would land on one already there. */
class FolderRenameCheckTest {
    private static ScriptMetadata s(String name, String folder) {
        return new ScriptMetadata("i", name, "", "", "", "", folder, "1.0");
    }

    @Test
    void renamingAlphaOntoBetaClashesOnTheirSharedInit() {
        List<ScriptMetadata> all = List.of(s("__init__", "Alpha"), s("only_a", "Alpha"), s("__init__", "Beta"));
        assertThat(FolderRenameCheck.clashes(all, "Alpha", "Beta")).containsExactly("Beta/__init__");
    }

    @Test
    void theComparisonIgnoresCaseAndLooksInSubfolders() {
        List<ScriptMetadata> all = List.of(s("Util", "Alpha/Sub"), s("util", "Beta/Sub"), s("x", "Other"));
        assertThat(FolderRenameCheck.clashes(all, "Alpha", "Beta")).containsExactly("Beta/Sub/util");
    }

    @Test
    void aRenameToAnUnusedNameHasNoClash() {
        List<ScriptMetadata> all = List.of(s("__init__", "Alpha"), s("__init__", "Beta"));
        assertThat(FolderRenameCheck.clashes(all, "Alpha", "Gamma")).isEmpty();
    }

    @Test
    void aScriptInTheFolderBeingRenamedIsNotAClashWithItself() {
        List<ScriptMetadata> all = List.of(s("a", "Alpha"));
        assertThat(FolderRenameCheck.clashes(all, "Alpha", "alpha")).isEmpty();
    }
}
