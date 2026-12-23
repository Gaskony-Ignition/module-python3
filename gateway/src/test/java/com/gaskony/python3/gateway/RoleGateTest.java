package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.gateway.dataroutes.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The role gate behind scripts/save, scripts/delete, call-script and pool-size, and the role names it accepts. */
class RoleGateTest {

    private static RoleResolver roles(String... names) {
        return new RoleResolver() {
            @Override
            Set<String> getRoles(RequestContext r) {
                return Set.of(names);
            }
        };
    }

    private static RequestContext request() {
        RequestContext req = mock(RequestContext.class);
        HttpServletRequest http = mock(HttpServletRequest.class);
        when(req.getRequest()).thenReturn(http);
        return req;
    }

    @AfterEach
    void reset() {
        Python3RestEndpoints.setRoleResolverForTesting(null);
        System.clearProperty("ignition.python3.roles.author");
        System.clearProperty("ignition.python3.roles.admin");
    }

    @Test
    void anAdministratorMayDoEverything() {
        Python3RestEndpoints.setRoleResolverForTesting(roles("Administrator"));
        assertThatCode(() -> Python3RestEndpoints.requireRole(request(), "save scripts", false)).doesNotThrowAnyException();
        assertThatCode(() -> Python3RestEndpoints.requireRole(request(), "change the pool size", true)).doesNotThrowAnyException();
    }

    @Test
    void aDesignerMayAuthorButNotResizeThePool() {
        Python3RestEndpoints.setRoleResolverForTesting(roles("Designer"));
        assertThatCode(() -> Python3RestEndpoints.requireRole(request(), "save scripts", false)).doesNotThrowAnyException();
        assertThatThrownBy(() -> Python3RestEndpoints.requireRole(request(), "change the pool size", true))
            .isInstanceOf(SecurityException.class).hasMessageContaining("Administrator");
    }

    @Test
    void aSignedInUserWithNoRoleIsToldWhichRolesWouldWork() {
        Python3RestEndpoints.setRoleResolverForTesting(roles("Operator"));
        assertThatThrownBy(() -> Python3RestEndpoints.requireRole(request(), "delete scripts", false))
            .isInstanceOf(SecurityException.class)
            .hasMessageContaining("delete scripts").hasMessageContaining("Administrator, Designer")
            .hasMessageContaining("ignition.python3.roles.author");
    }

    @Test
    void roleNamesCanBeConfiguredForAnotherIdentityProvider() {
        System.setProperty("ignition.python3.roles.author", "Engineering, PlantDev");
        System.setProperty("ignition.python3.roles.admin", "Ops");
        Python3RestEndpoints.setRoleResolverForTesting(roles("plantdev"));
        assertThatCode(() -> Python3RestEndpoints.requireRole(request(), "save scripts", false)).doesNotThrowAnyException();
        assertThatThrownBy(() -> Python3RestEndpoints.requireRole(request(), "change the pool size", true))
            .isInstanceOf(SecurityException.class).hasMessageContaining("Ops");
        // the default names no longer count once others are configured
        Python3RestEndpoints.setRoleResolverForTesting(roles("Designer"));
        assertThatThrownBy(() -> Python3RestEndpoints.requireRole(request(), "save scripts", false))
            .isInstanceOf(SecurityException.class);
        assertThat(ExecutionHandlers.mapRolesToSecurityMode(Set.of("Ops"))).isEqualTo(SecurityMode.DESIGNER_ADMIN);
        assertThat(ExecutionHandlers.mapRolesToSecurityMode(Set.of("Designer"))).isNull();
    }

    @Test
    void aCallerWithNoSessionAndNoTokenIsRefused() {
        Python3RestEndpoints.setRoleResolverForTesting(roles());
        assertThatThrownBy(() -> Python3RestEndpoints.requireRole(request(), "save scripts", false))
            .isInstanceOf(SecurityException.class);
    }
}
