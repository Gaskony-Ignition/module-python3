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
        assertThat(r).isEqualTo(Map.of("a", java.util.Arrays.asList(1, 2.5, "x", null, true)));
    }

    @Test
    void numbersComeBackOfTheSameKindAsInAGatewayScopeCall() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.scriptingCall(eq("exec"), anyString())).thenReturn(
            "{\"success\":true,\"result\":{\"days\":30,\"neg\":-7,\"big\":1099511627776,"
                + "\"huge\":1180591620717411303424,\"whole\":30.0,\"ratio\":0.5,\"flag\":false,\"none\":null}}");
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) new Python3ClientFunctions(() -> rpc).exec("x");
        assertThat(m.get("days")).isInstanceOf(Integer.class).isEqualTo(30);
        assertThat(m.get("neg")).isInstanceOf(Integer.class).isEqualTo(-7);
        assertThat(m.get("big")).isInstanceOf(Long.class).isEqualTo(1L << 40);
        assertThat(m.get("huge")).isEqualTo(java.math.BigInteger.TWO.pow(70));
        assertThat(m.get("whole")).isInstanceOf(Double.class).isEqualTo(30.0);
        assertThat(m.get("ratio")).isEqualTo(0.5);
        assertThat(m.get("flag")).isEqualTo(Boolean.FALSE);
        assertThat(m).containsEntry("none", null);
    }

    @Test
    void anErrorFromTheGatewayBecomesAnExceptionWithItsMessage() throws Exception {
        Python3Rpc rpc = mock(Python3Rpc.class);
        when(rpc.scriptingCall(anyString(), anyString())).thenReturn("{\"success\":false,\"error\":\"boom\"}");
        assertThatThrownBy(() -> new Python3ClientFunctions(() -> rpc).exec("x"))
            .isInstanceOf(RuntimeException.class).hasMessage("boom");
    }
}
