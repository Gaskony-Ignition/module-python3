package com.gaskony.python3.designer;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** What the Designer Console's save sends: the loaded script's own fields, not "Unknown" and "1.0". */
class SaveFieldsTest {

    private static SavedScript loaded() {
        return new SavedScript("id", "s", "code", "its description", "Dana", "c", "m", "Reports/Daily", "2.3", "3.12");
    }

    @Test
    void aSaveKeepsTheLoadedScriptsAuthorFolderVersionAndPython() {
        String[] f = Python3RestClient.saveFields(loaded(), null);
        assertThat(f).containsExactly("its description", "Dana", "Reports/Daily", "2.3", "3.12");
    }

    @Test
    void anExplicitDescriptionReplacesTheSavedOne() {
        assertThat(Python3RestClient.saveFields(loaded(), "new")[0]).isEqualTo("new");
        assertThat(Python3RestClient.saveFields(loaded(), "")[0]).isEmpty();
    }

    @Test
    void aNewScriptGetsDefaults() {
        assertThat(Python3RestClient.saveFields(null, "d")).containsExactly("d", "Unknown", "", "1.0", "");
    }
}
