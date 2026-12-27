// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import java.io.IOException;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;

/**
 * The network interfaces of this computer.
 */
public interface Adapters {
    List<Adapter> list() throws IOException;

    /** The address of this computer that the default route leaves from, when that can be told. */
    default Optional<InetAddress> routeAddress() {
        return Optional.empty();
    }
}
