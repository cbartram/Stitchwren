// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import java.net.InetAddress;
import java.time.Duration;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The sender of the app, with every connection ending at a fake machine on this computer. It lives in this package to
 * reach the constructor of {@link MachineClient} that only tests have.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Loopback {
    public static MachineSender sender(FakeMachine machine, Duration patience) {
        return new MachineSender(memory -> new MachineClient(memory, new MachineClient.Network(
                host -> new InetAddress[] {InetAddress.ofLiteral(FakeMachine.ADDRESS)}, InetAddress::isLoopbackAddress,
                machine.port())).withTimeouts(new Timeouts(patience, patience, patience)));
    }

    public static String fingerprint(FakeMachine machine) {
        var answered = (Reply.Answered<MachineInfo>) machine.client(FakeMachine.memory()).info(FakeMachine.ADDRESS);
        return answered.certificate().fingerprint();
    }
}
