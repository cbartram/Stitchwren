// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import java.net.InetAddress;
import java.util.List;

/**
 * A network interface of this computer, as far as the search cares about it.
 *
 * @param name        the short name, such as {@code en0} or {@code eth3}
 * @param displayName what the system calls it
 */
public record Adapter(String name, String displayName, boolean up, boolean loopback, boolean pointToPoint,
                      List<Address> addresses) {
    /** One address of the interface, with the number of bits that name its network. */
    public record Address(InetAddress ip, int prefix) {
    }

    public Adapter {
        addresses = List.copyOf(addresses);
    }
}
