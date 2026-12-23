package com.gaskony.python3.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Settings that 4.x honoured and 5.0.0 does not; a gateway still setting one is told at start-up. */
final class RemovedSettings {

    private static final Logger logger = LoggerFactory.getLogger(RemovedSettings.class);

    static final String[] NAMES = {
        "ignition.python3.admin.apikey", "ignition.python3.admin.requirehttps", "ignition.python3.admin.ip.whitelist",
        "ignition.python3.admin.trusted.proxies", "ignition.python3.enforce.signatures",
    };

    private RemovedSettings() { }

    static List<String> findSet(Function<String, String> lookup) {
        List<String> set = new ArrayList<>();
        for (String n : NAMES) {
            if (lookup.apply(n) != null) {
                set.add(n);
            }
        }
        return set;
    }

    /** One WARN per removed setting still present. Returns how many. */
    static int warn() {
        List<String> set = findSet(System::getProperty);
        for (String n : set) {
            logger.warn("{} is set but was removed in Python 3 Integration 5.0.0 and does nothing. Remove the line from ignition.conf. "
                + "Anything that called the REST API with the admin key must now sign in to the gateway and use POST /auth/session.", n);
        }
        return set.size();
    }
}
