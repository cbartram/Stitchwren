// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import io.github.cbartram.stitchwren.wifi.CertificateMemory;
import io.github.cbartram.stitchwren.wifi.MachineClient;
import io.github.cbartram.stitchwren.wifi.MachineInfo;
import io.github.cbartram.stitchwren.wifi.Reply;
import io.github.cbartram.stitchwren.wifi.Timeouts;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The real devices. A search remembers no certificate by address: what counts is the certificate kept with the machine
 * that the person picks.
 */
final class HomeDevices implements Devices {
    private static final int PORT = 443;
    private static final Timeouts SHORT =
            new Timeouts(Duration.ofSeconds(3), Duration.ofSeconds(8), Duration.ofSeconds(8));
    private static final Pattern BLOCKED =
            Pattern.compile("no route|unreachable|host is down|not permitted|permission denied");

    private static final CertificateMemory NOTHING = new CertificateMemory() {
        @Override
        public Optional<String> recall(String machine) {
            return Optional.empty();
        }

        @Override
        public void remember(String machine, String fingerprint) {
            // The fingerprint travels with what was found.
        }
    };

    @Override
    public Listening listens(InetAddress address, Duration limit) {
        try (Socket socket = new Socket(Proxy.NO_PROXY)) {
            socket.connect(new InetSocketAddress(address, PORT), Math.toIntExact(limit.toMillis()));
            return Listening.OPEN;
        } catch (IOException e) {
            return why(e);
        }
    }

    static Listening why(IOException e) {
        if (e instanceof SocketTimeoutException) {
            return Listening.SILENT;
        }
        String message = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if (e instanceof NoRouteToHostException || BLOCKED.matcher(message).find()) {
            return Listening.NO_WAY;
        }
        return e instanceof ConnectException && message.contains("refused") ? Listening.REFUSED : Listening.SILENT;
    }

    @Override
    public Reply<MachineInfo> info(String address) {
        return new MachineClient(NOTHING).withTimeouts(SHORT).info(address);
    }

    @Override
    public Reply<MachineInfo> infoPatiently(String address) {
        return new MachineClient(NOTHING).info(address);
    }
}
