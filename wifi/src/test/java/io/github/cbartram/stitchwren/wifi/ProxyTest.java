// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** Runs alone, since it changes settings of the whole program. */
@Isolated
class ProxyTest {
    @Test
    void aProxyOfTheProgramIsNotUsed() throws IOException {
        // A plain socket would ask this proxy, where nothing listens.
        Map<String, String> settings =
                Map.of("socksProxyHost", "127.0.0.1", "socksProxyPort", "1", "socksNonProxyHosts", "");
        Map<String, String> before = new HashMap<>();
        try (FakeMachine machine = new FakeMachine()) {
            settings.forEach((key, value) -> before.put(key, System.setProperty(key, value)));
            try {
                assertThat(machine.client(FakeMachine.memory()).status(FakeMachine.ADDRESS))
                        .isInstanceOf(Reply.Answered.class);
            } finally {
                before.forEach((key, value) -> {
                    if (value == null) {
                        System.clearProperty(key);
                    } else {
                        System.setProperty(key, value);
                    }
                });
            }
        }
    }
}
