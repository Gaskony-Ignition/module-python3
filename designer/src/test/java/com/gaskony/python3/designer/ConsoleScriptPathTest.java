package com.gaskony.python3.designer;

import com.gaskony.python3.Python3Rpc;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Script Console and the Project Browser load and save by the script's path (folder plus name), never by a bare
 * name: a Weekly/report opened and saved must not overwrite a top-level report, and a refused (409) load must not be
 * read as "a new script". Runs the client against a mocked Python3Rpc and checks exactly what it sends.
 */
class ConsoleScriptPathTest {

    private static String found(String name, String folder) {
        return "{\"success\":true,\"script\":{\"id\":\"i\",\"name\":\"" + name + "\",\"code\":\"old\",\"description\":\"d\","
            + "\"author\":\"Dana\",\"createdDate\":\"c\",\"lastModified\":\"m\",\"folderPath\":\"" + folder
            + "\",\"version\":\"2.0\",\"pythonVersion\":\"3.12\"}}";
    }

    private static Python3RestClient client(Python3Rpc rpc) {
        return new Python3RestClient("unused") {
            @Override Python3Rpc rpc() {
                return rpc;
            }
        };
    }

    @Test
    void thePathOfATopLevelScriptIsExactAndOfAFolderScriptIsFolderSlashName() {
        SavedScript top = new SavedScript("i", "report", "", "", "", "", "", "", "1.0", "");
        assertThat(new ScriptMetadata("i", "report", "", "", "", "", "", "1.0").getPath()).isEqualTo("/report");
        assertThat(new ScriptMetadata("i", "report", "", "", "", "", "Weekly", "1.0").getPath()).isEqualTo("Weekly/report");
        assertThat(Python3RestClient.exactPath("report")).isEqualTo("/report");
        assertThat(Python3RestClient.exactPath("/report")).isEqualTo("/report");
        assertThat(Python3RestClient.exactPath("Weekly/report")).isEqualTo("Weekly/report");
        assertThat(top.getName()).isEqualTo("report");
    }

    @Test
    void savingAScriptOpenedFromAFolderLoadsAndSavesThatFolderNotTheTopLevelOne() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.loadScript("Weekly/report")).thenReturn(found("report", "Weekly"));
        when(rpc.saveScript(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
            .thenReturn("{\"success\":true}");
        client(rpc).saveScript("Weekly/report", "edited", null);
        // it is loaded by its path, and saved into folder Weekly keeping its own fields; no previousPath, so nothing is moved
        verify(rpc).loadScript("Weekly/report");
        verify(rpc).saveScript("report", "edited", "d", "Dana", "Weekly", "2.0", "3.12", "");
    }

    @Test
    void aTopLevelScriptIsLoadedAsSlashNameSoItNeverMatchesAScriptInAFolder() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.loadScript("/report")).thenReturn(found("report", ""));
        when(rpc.saveScript(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
            .thenReturn("{\"success\":true}");
        client(rpc).saveScript("/report", "edited", null);
        verify(rpc).loadScript("/report");
        verify(rpc).saveScript("report", "edited", "d", "Dana", "", "2.0", "3.12", "");
    }

    @Test
    void aRefusedLoadIsAnErrorNotANewScript() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.loadScript(anyString())).thenThrow(new RuntimeException("'__init__' is in more than one folder. Say which: use Folder/Name."));
        assertThatThrownBy(() -> client(rpc).saveScript("Alpha/__init__", "edited", null))
            .isInstanceOf(IOException.class).hasMessageContaining("Say which");
        verify(rpc, never()).saveScript(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aScriptTheGatewayDoesNotHaveIsSavedAsNewInItsFolder() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.loadScript(anyString())).thenReturn("{\"success\":false,\"message\":\"Script not found\"}");
        when(rpc.saveScript(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
            .thenReturn("{\"success\":true}");
        client(rpc).saveScript("Weekly/fresh", "code", "a description");
        verify(rpc).saveScript(eq("fresh"), eq("code"), eq("a description"), eq("Unknown"), eq("Weekly"), eq("1.0"), eq(""), eq(""));
    }

    @Test
    void aConsoleSaveOfAScriptThatWasRenamedOrDeletedWritesNothing() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.loadScript("Weekly/report")).thenReturn("{\"success\":false,\"message\":\"Script not found\"}");
        assertThatThrownBy(() -> client(rpc).saveExisting("Weekly/report", "edited", "h1"))
            .isInstanceOf(IOException.class).hasMessageContaining("no longer there").hasMessageContaining("Save As");
        verify(rpc, never()).saveScript(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aConsoleSaveOfAScriptThatIsThereKeepsItsFields() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.loadScript("Weekly/report")).thenReturn(found("report", "Weekly"));
        when(rpc.saveLoadedScript(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
            .thenReturn("{\"success\":true,\"hash\":\"h2\"}");
        assertThat(client(rpc).saveExisting("Weekly/report", "edited", "h1")).isEqualTo("h2");
        // the hash the editor loaded goes to the gateway, which refuses the save if the script has changed since
        verify(rpc).saveLoadedScript("report", "edited", "d", "Dana", "Weekly", "2.0", "3.12", "h1");
    }

    @Test
    void createGoesThroughTheCreateOnlyCallAndAnExistingScriptRefusesIt() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.createScript("report", "c", "d", "Designer", "Weekly", "1.0", "")).thenReturn("{\"success\":true}");
        client(rpc).createScript("Weekly/report", "c", "d");
        verify(rpc, never()).saveScript(any(), any(), any(), any(), any(), any(), any(), any());
        when(rpc.createScript(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
            .thenThrow(new RuntimeException("A script named 'report' already exists in folder 'Weekly'."));
        assertThatThrownBy(() -> client(rpc).createScript("Weekly/report", "c", "d"))
            .isInstanceOf(IOException.class).hasMessageContaining("already exists");
    }
}
