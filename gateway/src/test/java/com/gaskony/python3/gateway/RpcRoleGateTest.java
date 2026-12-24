package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.gateway.clientcomm.ClientReqSession;
import com.inductiveautomation.ignition.gateway.rpc.RpcDelegate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The gateway decides who may use the RPC surface. A real Designer or Vision session cannot be opened by the live
 * suites, so the session is supplied here and the gate itself is what is tested.
 */
class RpcRoleGateTest {

    @TempDir Path dir;

    private static ClientReqSession session(boolean designer) {
        ClientReqSession s = mock(ClientReqSession.class);
        when(s.isValid()).thenReturn(true);
        when(s.isDesigner()).thenReturn(designer);
        when(s.getAttribute(ClientReqSession.SESSION_USER)).thenReturn(mock(ClientReqSession.User.class));
        return s;
    }

    private static Python3RpcHandler handler(boolean designer, Set<String> roles, GatewayHook hook) {
        ClientReqSession s = session(designer);
        return new Python3RpcHandler(hook) {
            @Override ClientReqSession currentSession() {
                return s;
            }
            @Override Set<String> sessionRoles(ClientReqSession x) {
                return roles;
            }
        };
    }

    @AfterEach
    void clear() {
        System.clearProperty("ignition.python3.roles.client.exec");
        System.clearProperty("ignition.python3.roles.client.script");
        System.clearProperty("ignition.python3.roles.author");
    }

    /**
     * The 8.3 RPC router refuses a Vision client ("client is missing required permission") on any method without
     * RunsOnClient, before the gate above runs. scriptingCall is the one a Vision client uses; no other may be reached.
     */
    @Test
    void onlyScriptingCallIsOpenToVisionClientsAtTheRouter() throws Exception {
        for (java.lang.reflect.Method m : com.gaskony.python3.Python3Rpc.class.getMethods()) {
            RpcDelegate.RunsOnClient a = Python3RpcHandler.class.getMethod(m.getName(), m.getParameterTypes())
                .getAnnotation(RpcDelegate.RunsOnClient.class);
            if (m.getName().equals("scriptingCall")) {
                assertThat(a).as("scriptingCall must carry RunsOnClient, or no Vision client call reaches the gateway").isNotNull();
                assertThat(a.clientPermissionId()).isEqualTo("unrestricted");
            } else {
                assertThat(a).as(m.getName() + " must stay Designer-only").isNull();
            }
        }
    }

    @Test
    void aVisionUserWithNoRoleCannotRunCodeButCanCallASavedScript() {
        Python3RpcHandler h = handler(false, Set.of("Operator"), mock(GatewayHook.class));
        for (String f : new String[] {"exec", "eval", "callModule"}) {
            assertThatThrownBy(() -> h.requireScriptingRole(f)).isInstanceOf(SecurityException.class)
                .hasMessageContaining("Vision client").hasMessageContaining("Administrator");
        }
        assertThatCode(() -> h.requireScriptingRole("callScript")).doesNotThrowAnyException();
    }

    /** N32: with the default empty callScript role list, a Vision session with no user attribute is still refused. */
    @Test
    void aVisionSessionWithNoSignedInUserIsRefusedEverything() {
        ClientReqSession s = mock(ClientReqSession.class);
        when(s.isValid()).thenReturn(true);
        when(s.isDesigner()).thenReturn(false);
        Python3RpcHandler h = new Python3RpcHandler(mock(GatewayHook.class)) {
            @Override ClientReqSession currentSession() {
                return s;
            }
            @Override Set<String> sessionRoles(ClientReqSession x) {
                return Set.of("Administrator");
            }
        };
        for (String f : new String[] {"callScript", "exec", "eval", "callModule"}) {
            assertThatThrownBy(() -> h.requireScriptingRole(f)).isInstanceOf(SecurityException.class)
                .hasMessageContaining("signed-in user");
        }
    }

    @Test
    void aVisionUserWithAnAuthorRoleMayRunCode() {
        Python3RpcHandler h = handler(false, Set.of("Designer"), mock(GatewayHook.class));
        assertThatCode(() -> h.requireScriptingRole("exec")).doesNotThrowAnyException();
    }

    @Test
    void aDesignerSessionMayUseEverythingAndTheRolesAreConfigurable() {
        assertThatCode(() -> handler(true, Set.of(), mock(GatewayHook.class)).requireScriptingRole("exec")).doesNotThrowAnyException();
        System.setProperty("ignition.python3.roles.client.exec", "Scripters");
        System.setProperty("ignition.python3.roles.client.script", "Runners");
        Python3RpcHandler h = handler(false, Set.of("Scripters"), mock(GatewayHook.class));
        assertThatCode(() -> h.requireScriptingRole("exec")).doesNotThrowAnyException();
        assertThatThrownBy(() -> h.requireScriptingRole("callScript")).isInstanceOf(SecurityException.class).hasMessageContaining("Runners");
    }

    @Test
    void savingAndDeletingOverRpcNeedAnAuthorRole() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        Python3RpcHandler none = handler(true, Set.of("Operator"), hook);
        assertThatThrownBy(() -> none.saveScript("x", "result=1", "", "me", "", "1.0", "", "")).isInstanceOf(SecurityException.class).hasMessageContaining("save scripts");
        assertThatThrownBy(() -> none.deleteScript("x")).isInstanceOf(SecurityException.class).hasMessageContaining("delete scripts");
        assertThat(repo.listScripts()).isEmpty();
        handler(true, Set.of("Designer"), hook).saveScript("x", "result=1", "", "me", "", "1.0", "", "");
        assertThat(repo.listScripts()).hasSize(1);
    }

    @Test
    void aDesignerSaveKeepsTheScriptsFolderDescriptionVersionAndPython() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        repo.saveScript("keep", "result=1", "a description", "me", "Reports/Daily", "2.0", "3.12");
        // what the Designer client really sends: it turns nulls into "" but passes the loaded script's own values back
        handler(true, Set.of("Administrator"), hook).saveScript("keep", "result=2", "a description", "me", "Reports/Daily", "2.0", "3.12", "");
        Python3ScriptRepository.SavedScript s = repo.loadScript("keep");
        assertThat(s.getCode()).isEqualTo("result=2");
        assertThat(s.getFolderPath()).isEqualTo("Reports/Daily");
        assertThat(s.getDescription()).isEqualTo("a description");
        assertThat(s.getVersion()).isEqualTo("2.0");
        assertThat(s.getPythonVersion()).isEqualTo("3.12");
    }

    @Test
    void anRpcCallerThatSendsNullKeepsWhatIsSavedThoughTheDesignerClientCannotSendNull() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        repo.saveScript("keep2", "result=1", "d", "me", "Reports/Daily", "2.0", "3.12");
        handler(true, Set.of("Administrator"), hook).saveScript("keep2", "result=2", null, "me", null, null, "", "");
        Python3ScriptRepository.SavedScript s = repo.loadScript("keep2");
        assertThat(s.getFolderPath()).isEqualTo("Reports/Daily");
        assertThat(s.getDescription()).isEqualTo("d");
    }

    /** Sends exactly the calls the Designer client now makes (Python3RestClient: load by exact path, save with the loaded fields). */
    @Test
    void theDesignersExactPathCallsNeverTouchAScriptOfTheSameNameElsewhere() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        Python3RpcHandler h = handler(true, Set.of("Designer"), hook);
        repo.saveScript("report", "result='top'", "", "me", "", "1.0", "");
        repo.saveScript("report", "result='weekly'", "wd", "me", "Weekly", "2.0", "3.12");
        repo.saveScript("__init__", "result='alpha'", "", "me", "Alpha", "1.0", "");
        repo.saveScript("__init__", "result='beta'", "", "me", "Beta", "1.0", "");

        // open Weekly/report, edit, Save
        assertThat(h.loadScript("Weekly/report")).contains("result='weekly'");
        h.saveScript("report", "result='weekly edited'", "wd", "me", "Weekly", "2.0", "3.12", "");
        assertThat(repo.loadScriptByPath("Weekly/report").getCode()).isEqualTo("result='weekly edited'");
        assertThat(repo.loadScriptByPath("/report").getCode()).isEqualTo("result='top'");
        // the top-level one is opened as /report and saved with folder ""
        assertThat(h.loadScript("/report")).contains("result='top'");
        h.saveScript("report", "result='top edited'", "", "me", "", "1.0", "", "");
        assertThat(repo.loadScriptByPath("Weekly/report").getCode()).isEqualTo("result='weekly edited'");
        // __init__ in two folders: a bare load is refused, the exact paths load and save each their own
        assertThatThrownBy(() -> h.loadScript("__init__")).hasMessageContaining("Folder/Name");
        h.saveScript("__init__", "result='alpha edited'", "", "me", "Alpha", "1.0", "", "");
        assertThat(repo.loadScriptByPath("Alpha/__init__").getCode()).isEqualTo("result='alpha edited'");
        assertThat(repo.loadScriptByPath("Beta/__init__").getCode()).isEqualTo("result='beta'");
        assertThat(repo.loadScriptByPath("/__init__")).isNull();
        // "/__init__" means the top level only: there is none, so a new script is saved there, never one from a folder
        assertThat(h.loadScript("/__init__")).contains("\"success\":false");
    }

    @Test
    void anRpcCreateRefusesAnExistingScriptAndNeedsAnAuthorRole() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        repo.saveScript("mine", "result='precious'", "", "me", "F", "1.0", "");
        Python3RpcHandler h = handler(true, Set.of("Designer"), hook);
        assertThatThrownBy(() -> h.createScript("mine", "result='new'", "", "me", "F", "1.0", ""))
            .isInstanceOf(ScriptConflictException.class);
        assertThat(repo.loadScriptByPath("F/mine").getCode()).isEqualTo("result='precious'");
        assertThat(h.createScript("fresh", "result=1", "", "me", "F", "1.0", "")).contains("true");
        assertThatThrownBy(() -> handler(true, Set.of("Nobody"), hook).createScript("x", "result=1", "", "me", "", "1.0", ""))
            .isInstanceOf(SecurityException.class);
    }

    @Test
    void anRpcSaveAppliesTheSameLimitsAsRest() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        Python3RpcHandler h = handler(true, Set.of("Administrator"), hook);
        assertThatThrownBy(() -> h.saveScript("../escape", "result=1", "", "me", "", "1.0", "", ""))
            .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> h.saveScript("ok", "result=1", "", "me", "../../up", "1.0", "", ""))
            .isInstanceOf(RuntimeException.class);
        assertThat(repo.listScripts()).isEmpty();
    }

    @Test
    void renamingOverRpcCarriesThePythonAcrossWhenTheClientSendsIt() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        repo.saveScript("old", "result=1", "d", "me", "", "1.0", "3.13");
        handler(true, Set.of("Administrator"), hook).saveScript("new", "result=1", "d", "me", "", "1.0", "3.13", "");
        assertThat(repo.loadScript("new").getPythonVersion()).isEqualTo("3.13");
    }

    /** Runs the real role read (no override) against the session attribute Ignition 8.3 sets at login. */
    private static Python3RpcHandler realRoleHandler(Object authUser, boolean designer, GatewayHook hook) {
        ClientReqSession s = session(designer);
        when(s.getAttribute(ClientReqSession.SESSION_USER)).thenReturn(authUser);
        return new Python3RpcHandler(hook) {
            @Override ClientReqSession currentSession() {
                return s;
            }
        };
    }

    @Test
    void rolesAreReadFromTheClientReqSessionUserIgnitionStoresAtLogin() throws Exception {
        ClientReqSession.User user = mock(ClientReqSession.User.class);
        when(user.getRoles()).thenReturn(com.google.common.collect.ImmutableList.of("Administrator"));
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        Python3RpcHandler h = realRoleHandler(user, true, hook);
        assertThat(h.sessionRoles(h.currentSession())).containsExactly("Administrator");
        h.saveScript("real", "result=1", "", "me", "", "1.0", "", "");     // an Administrator's Designer save works
        assertThat(repo.listScripts()).hasSize(1);
        h.deleteScript("real");
        assertThat(repo.listScripts()).isEmpty();
        assertThatCode(() -> realRoleHandler(user, false, hook).requireScriptingRole("exec")).doesNotThrowAnyException();
    }

    @Test
    void aUserWithoutAnAuthorRoleIsStillRefusedWithTheRealRead() {
        ClientReqSession.User user = mock(ClientReqSession.User.class);
        when(user.getRoles()).thenReturn(com.google.common.collect.ImmutableList.of("Operator"));
        Python3RpcHandler h = realRoleHandler(user, true, mock(GatewayHook.class));
        assertThatThrownBy(() -> h.requireAuthorRole("save scripts")).isInstanceOf(SecurityException.class);
    }

    @Test
    void anExplicitEmptyFolderMovesToTheTopAndAnEmptyDescriptionClearsIt() throws Exception {
        GatewayHook hook = mock(GatewayHook.class);
        Python3ScriptRepository repo = new Python3ScriptRepository(dir);
        when(hook.getScriptRepository()).thenReturn(repo);
        repo.saveScript("mv", "result=1", "to be cleared", "me", "Deep/Folder", "1.0", "");
        handler(true, Set.of("Administrator"), hook).saveScript("mv", "result=1", "", "me", "", "1.0", "", "");
        Python3ScriptRepository.SavedScript s = repo.loadScript("mv");
        assertThat(s.getFolderPath()).isEmpty();
        assertThat(s.getDescription()).isEmpty();
    }
}
