// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads the network interfaces and the default route from the system. It sends nothing.
 */
final class ComputerAdapters implements Adapters {
    interface Reading<T> {
        Adapter read(T source) throws IOException;
    }

    static <T> List<Adapter> readEach(List<T> sources, Reading<T> reading) throws IOException {
        List<Adapter> adapters = new ArrayList<>();
        for (T source : sources) {
            try {
                adapters.add(reading.read(source));
            } catch (IOException | RuntimeException e) {
                // One that can't be read, such as one that just went away, says nothing about the others.
                System.getLogger(ComputerAdapters.class.getName())
                        .log(System.Logger.Level.DEBUG, "A network interface was skipped", e);
            }
        }
        return adapters;
    }

    @Override
    public List<Adapter> list() throws IOException {
        return readEach(NetworkInterface.networkInterfaces().toList(), each -> new Adapter(each.getName(),
                String.valueOf(each.getDisplayName()), each.isUp(), each.isLoopback(), each.isPointToPoint(),
                each.getInterfaceAddresses().stream()
                        .map(address -> new Adapter.Address(address.getAddress(), address.getNetworkPrefixLength()))
                        .toList()));
    }

    /**
     * Connecting a socket for datagrams only makes the system choose a route. Nothing is sent. The address is one that
     * is set aside for documents, so it is nobody's.
     */
    @Override
    public Optional<InetAddress> routeAddress() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(new InetSocketAddress(InetAddress.ofLiteral("192.0.2.1"), 9));
            return Optional.ofNullable(socket.getLocalAddress()).filter(local -> !local.isAnyLocalAddress());
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }
}
