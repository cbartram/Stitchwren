// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import io.github.cbartram.stitchwren.wifi.MachineInfo;
import io.github.cbartram.stitchwren.wifi.Reply;
import java.net.InetAddress;
import java.time.Duration;

/**
 * The devices in the network. Both calls block, and both end at once when their thread, which must be a virtual one, is
 * interrupted: that closes the socket.
 */
public interface Devices {
    enum Listening {
        /** The connection was made. */
        OPEN,
        /** The device said no, so there is one. */
        REFUSED,
        /** Nothing came back in time. */
        SILENT,
        /** The system didn't let the connection out. A Mac does this when the person said no. */
        NO_WAY
    }

    /** Connects to the port of a machine and closes again. Nothing is sent. */
    Listening listens(InetAddress address, Duration limit);

    /** Asks a device that listens who it is, with a short limit. */
    Reply<MachineInfo> info(String address);

    /** The same for an address that the person typed, where a slow machine gets its time. */
    Reply<MachineInfo> infoPatiently(String address);
}
