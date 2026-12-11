package com.gaskony.python3.gateway;

import com.gaskony.python3.ApiEndpoints;
import com.inductiveautomation.ignition.gateway.dataroutes.RouteGroup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Runs the real {@code mountRoutes} against a recording RouteGroup and checks which paths get
 * mounted. The interactive shell routes were removed because they ran Python for any
 * gateway-authenticated session without the token, HTTPS or IP-whitelist checks.
 */
class Python3RouteRegistrationTest {

    @AfterEach
    void resetStatics() {
        Python3RestEndpoints.activeContext = null;
    }

    private List<String> mountedPaths() {
        RouteGroup group = mock(RouteGroup.class);
        RouteGroup.RouteMounter mounter = mock(RouteGroup.RouteMounter.class, Mockito.RETURNS_SELF);
        when(group.newRoute(anyString())).thenReturn(mounter);

        Python3RestEndpoints.mountRoutes(group);

        ArgumentCaptor<String> paths = ArgumentCaptor.forClass(String.class);
        verify(group, atLeastOnce()).newRoute(paths.capture());
        return paths.getAllValues();
    }

    @Test
    void shellInteractiveRoutesAreNotMounted() {
        assertThat(mountedPaths()).noneMatch(p -> p.contains("shell"));
    }

    @Test
    void executeRouteIsStillMounted() {
        assertThat(mountedPaths()).contains(ApiEndpoints.ROUTE_EXEC).hasSize(39);
    }
}
