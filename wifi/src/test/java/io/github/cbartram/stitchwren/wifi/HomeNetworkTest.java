// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HomeNetworkTest {
    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.1", "10.255.255.254", "172.16.0.1", "172.31.255.1", "192.168.0.1",
        "169.254.10.10", "fc00::1", "fd12:3456::7", "fe80::1", "::ffff:192.168.1.5", "fe80::5efe:c0a8:105"})
    void allowsPrivateAndLinkLocalAddresses(String address) {
        assertThat(HomeNetwork.allows(InetAddress.ofLiteral(address))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "9.255.255.255", "11.0.0.1", "172.15.0.1", "172.32.0.1", "192.167.1.1",
        "169.253.1.1", "100.64.0.1", "127.0.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255", "::1", "::",
        "2001:db8::1", "64:ff9b::a00:1", "2002:a00:1::", "ff02::1", "fec0::1", "::ffff:8.8.8.8", "::10.0.0.1",
        "fe80::5efe:808:808", "fd00::200:5efe:808:808"})
    void refusesEverythingElse(String address) {
        assertThat(HomeNetwork.allows(InetAddress.ofLiteral(address))).isFalse();
    }
}
