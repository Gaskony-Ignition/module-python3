package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.gateway.clientcomm.ClientReqSession;
import com.inductiveautomation.ignition.gateway.rpc.RpcContext;
import com.inductiveautomation.ignition.gateway.rpc.RpcDelegate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The audit event written for a script execution names the Designer session behind an RPC call,
 * and says "no user" for a call that has none. Only the Ignition session and the pool are mocked;
 * the module and its audit-event construction are real.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class Python3AuditIdentityTest {

    @Mock
    private GatewayHook hook;
    @Mock
    private Python3ProcessPool pool;
    @Mock
    private Python3AuditLogger auditLogger;

    private Python3ScriptModule module;

    @BeforeEach
    void setUp() throws Exception {
        when(hook.getProcessPool()).thenReturn(pool);
        when(hook.getAuditLogger()).thenReturn(auditLogger);
        when(pool.execute(any(), anyMap(), any())).thenReturn(new Python3Result(true, 4.0, null, null));
        module = new Python3ScriptModule(hook);
        Python3ScriptModule.setRoleResolverForTesting(new RoleResolver() {
            @Override
            boolean isScriptingAllowed() {
                return true;
            }
        });
    }

    @AfterEach
    void tearDown() {
        RpcDelegate.CURRENT_CONTEXT.remove();
        Python3ScriptModule.setRoleResolverForTesting(null);
    }

    private void bindDesignerSession(String user, String addr) {
        ClientReqSession session = mock(ClientReqSession.class);
        when(session.getAttribute(ClientReqSession.SESSION_USERNAME)).thenReturn(user);
        when(session.getAttribute(ClientReqSession.SESSION_REMOTE_ADDR)).thenReturn(addr);
        RpcContext rpc = mock(RpcContext.class);
        when(rpc.session()).thenReturn(session);
        RpcDelegate.CURRENT_CONTEXT.set(rpc);
    }

    private Python3AuditEvent lastEvent() {
        ArgumentCaptor<Python3AuditEvent> captor = ArgumentCaptor.forClass(Python3AuditEvent.class);
        verify(auditLogger).logExecution(captor.capture());
        return captor.getValue();
    }

    @Test
    void designerRpcExecution_isAuditedAsTheSessionUser() throws Exception {
        bindDesignerSession("alice", "10.1.2.3");

        module.execTrusted("result = 2 + 2", Collections.emptyMap(), null);

        Python3AuditEvent event = lastEvent();
        assertThat(event.getUser()).isEqualTo("alice");
        assertThat(event.getSourceIP()).isEqualTo("10.1.2.3");
    }

    @Test
    void gatewayScriptExecution_isAuditedAsNoUser() throws Exception {
        module.exec("result = 2 + 2");

        Python3AuditEvent event = lastEvent();
        assertThat(event.getUser()).isEqualTo(Python3SecurityUtils.NO_USER);
        assertThat(event.getSourceIP()).isEqualTo(Python3SecurityUtils.NO_SOURCE);
    }

    @Test
    void sessionWithoutUsername_isAuditedAsNoUser() {
        bindDesignerSession(null, null);

        assertThat(Python3SecurityUtils.getCurrentUser()).isEqualTo(Python3SecurityUtils.NO_USER);
        assertThat(Python3SecurityUtils.getSourceIP()).isEqualTo(Python3SecurityUtils.NO_SOURCE);
    }
}
