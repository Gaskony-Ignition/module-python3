package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.inductiveautomation.ignition.gateway.dataroutes.RequestContext;
import com.inductiveautomation.ignition.gateway.dataroutes.RouteHandler;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** GAS-583: the run limit is per signed-in user, and a refusal is a 429 with Retry-After. */
class RunLimitTest {

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final RouteHandler ok = (req, res) -> "ran";

    @BeforeEach
    void setUp() {
        Python3RestEndpoints.resetRateLimitsForTesting();
        Python3RestEndpoints.rateClock = now::get;
    }

    @AfterEach
    void tearDown() {
        Python3RestEndpoints.resetRateLimitsForTesting();
        Python3RestEndpoints.rateClock = System::currentTimeMillis;
        Python3RestEndpoints.setRoleResolverForTesting(null);
    }

    private static RequestContext request(String addr) {
        RequestContext req = mock(RequestContext.class);
        HttpServletRequest http = mock(HttpServletRequest.class);
        when(req.getRequest()).thenReturn(http);
        when(http.getRemoteAddr()).thenReturn(addr);
        return req;
    }

    private void signedIn(RequestContext req, String user) {
        RoleResolver r = Python3RestEndpoints.roleResolverForTesting();
        RoleResolver stub = new RoleResolver() {
            @Override
            Optional<String> getUserKey(RequestContext rc) {
                if (rc == req) {
                    return Optional.of("default/" + user);
                }
                return r.getUserKey(rc);
            }
        };
        Python3RestEndpoints.setRoleResolverForTesting(stub);
    }

    @Test
    void twoUsersBehindOneAddressEachHaveTheirOwnHundred() throws Exception {
        RequestContext alice = request("10.0.0.1");
        RequestContext bob = request("10.0.0.1");
        signedIn(alice, "alice");
        signedIn(bob, "bob");
        RouteHandler h = Python3RestEndpoints.runLimited(ok);
        for (int i = 0; i < 100; i++) {
            assertThat(h.handle(alice, mock(HttpServletResponse.class))).isEqualTo("ran");
        }
        HttpServletResponse refused = mock(HttpServletResponse.class);
        assertThat(h.handle(alice, refused)).isInstanceOf(JsonObject.class);
        verify(refused).setStatus(429);
        HttpServletResponse bobRes = mock(HttpServletResponse.class);
        assertThat(h.handle(bob, bobRes)).isEqualTo("ran");
        verify(bobRes, never()).setStatus(429);
    }

    @Test
    void aRefusalIs429WithRetryAfterUntilTheMinuteEnds() throws Exception {
        RequestContext anon = request("10.0.0.2");
        RouteHandler h = Python3RestEndpoints.runLimited(ok);
        for (int i = 0; i < 100; i++) {
            h.handle(anon, mock(HttpServletResponse.class));
        }
        now.addAndGet(20_500);
        HttpServletResponse res = mock(HttpServletResponse.class);
        JsonObject body = (JsonObject) h.handle(anon, res);
        verify(res).setStatus(429);
        verify(res).setHeader("Retry-After", "40");
        assertThat(body.toString()).contains("100 runs a minute per user");
        now.addAndGet(39_500);
        assertThat(h.handle(anon, mock(HttpServletResponse.class))).isEqualTo("ran");
    }

    @Test
    void aCallerWithNoUserIsCountedByAddress() {
        assertThat(Python3RestEndpoints.getClientId(request("10.0.0.3"))).isEqualTo("addr:10.0.0.3");
        RequestContext u = request("10.0.0.3");
        signedIn(u, "carol");
        assertThat(Python3RestEndpoints.getClientId(u)).isEqualTo("user:default/carol");
    }
}
