// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.Test;

/** Only reads errors. Nothing connects. */
class HomeDevicesTest {
    @Test
    void tellsABlockedConnectionFromAnEmptyAddress() {
        assertEquals(Devices.Listening.SILENT, why(new SocketTimeoutException("Connect timed out")));
        assertEquals(Devices.Listening.REFUSED, why(new ConnectException("Connection refused: connect")));
        assertEquals(Devices.Listening.NO_WAY, why(new NoRouteToHostException("No route to host")));
        assertEquals(Devices.Listening.NO_WAY, why(new SocketException("Network is unreachable: connect")));
        assertEquals(Devices.Listening.NO_WAY, why(new ConnectException("Host is down")));
        assertEquals(Devices.Listening.NO_WAY, why(new SocketException("Operation not permitted")));
        assertEquals(Devices.Listening.SILENT, why(new SocketException("Socket closed")));
    }

    private static Devices.Listening why(IOException e) {
        return HomeDevices.why(e);
    }
}
