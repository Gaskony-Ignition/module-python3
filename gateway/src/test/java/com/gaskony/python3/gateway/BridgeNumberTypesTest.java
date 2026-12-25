package com.gaskony.python3.gateway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Python ints come back across the bridge as Java Integer / Long / BigInteger, and floats as Double. Runs a real
 * python3 subprocess (the pool tests' requirement). Before the fix Gson read every JSON number as a Double, so a
 * Designer run returning {@code {'days': 30}} showed {@code days=30.0}.
 */
class BridgeNumberTypesTest {

    private Python3Executor executor;

    @BeforeEach
    void start() throws Exception {
        executor = new Python3Executor("python3");
    }

    @AfterEach
    void stop() {
        executor.shutdown();
    }

    @Test
    @SuppressWarnings("unchecked")
    void anExecResultKeepsEachNumbersKind() throws Exception {
        Python3Result r = executor.execute(
                "result = {'days': 30, 'neg': -7, 'big': 2**40, 'huge': 2**70, 'ratio': 0.5, 'whole': 30.0,"
                        + " 'items': [1, 2.0], 'flag': True}", Collections.emptyMap());
        assertThat(r.isSuccess()).as(r.getError()).isTrue();
        Map<String, Object> m = (Map<String, Object>) r.getResult();
        assertThat(m.get("days")).isInstanceOf(Integer.class).isEqualTo(30);
        assertThat(m.get("neg")).isInstanceOf(Integer.class).isEqualTo(-7);
        assertThat(m.get("big")).isInstanceOf(Long.class).isEqualTo(1L << 40);
        assertThat(m.get("huge")).isInstanceOf(BigInteger.class).isEqualTo(BigInteger.TWO.pow(70));
        assertThat(m.get("ratio")).isInstanceOf(Double.class).isEqualTo(0.5);
        assertThat(m.get("whole")).isInstanceOf(Double.class).isEqualTo(30.0);
        assertThat((List<Object>) m.get("items")).containsExactly(1, 2.0);
        assertThat(((List<Object>) m.get("items")).get(0)).isInstanceOf(Integer.class);
        assertThat(m.get("flag")).isEqualTo(Boolean.TRUE);
    }

    @Test
    void anEvalOfAnIntIsAnInteger() throws Exception {
        Python3Result r = executor.evaluate("6 * 7", Collections.emptyMap());
        assertThat(r.isSuccess()).as(r.getError()).isTrue();
        assertThat(r.getResult()).isInstanceOf(Integer.class).isEqualTo(42);
    }

    @Test
    void theDesignerConsoleShowsTheResultAsJsonWithItsInts() throws Exception {
        Python3Result r = executor.execute("result = {'days': 30, 'ratio': 0.5, 'name': 'x'}", Collections.emptyMap());
        assertThat(Python3RpcHandler.displayText(r.getResult())).isEqualTo("{\"days\":30,\"ratio\":0.5,\"name\":\"x\"}");
        assertThat(Python3RpcHandler.displayText("plain text")).isEqualTo("plain text");
        assertThat(Python3RpcHandler.displayText(null)).isNull();
    }
}
