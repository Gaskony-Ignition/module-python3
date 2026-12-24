package com.gaskony.python3.gateway;

import com.gaskony.python3.Python3ClientFunctions;
import com.gaskony.python3.Python3Rpc;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The Designer and Vision client side of system.python3.*: what it sends over RPC and what it hands back. */
class ClientFunctionsJsonTest {

    @Test
    void callScriptSendsPathArgsKwargsAndVersionAndReturnsTypedResult() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.scriptingCall(eq("callScript"), anyString())).thenReturn("{\"success\":true,\"result\":{\"a\":[1,2.5,\"x\",null,true]}}");
        Object r = new Python3ClientFunctions(() -> rpc).callScript("F/s", List.of(1, "two"), Map.of("k", 3), "3.12");
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(rpc).scriptingCall(eq("callScript"), sent.capture());
        assertThat(sent.getValue()).isEqualTo("[\"F/s\",[1,\"two\"],{\"k\":3},\"3.12\"]");
        assertThat(r).isEqualTo(Map.of("a", java.util.Arrays.asList(1.0, 2.5, "x", null, true)));
    }

    @Test
    void anErrorFromTheGatewayBecomesAnExceptionWithItsMessage() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.scriptingCall(anyString(), anyString())).thenReturn("{\"success\":false,\"error\":\"boom\"}");
        assertThatThrownBy(() -> new Python3ClientFunctions(() -> rpc).exec("x"))
            .isInstanceOf(RuntimeException.class).hasMessage("boom");
    }
}
