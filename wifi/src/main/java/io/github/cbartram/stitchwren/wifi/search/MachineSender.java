// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.wifi.CertificateMemory;
import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.MachineClient;
import io.github.cbartram.stitchwren.wifi.MachineInfo;
import io.github.cbartram.stitchwren.wifi.SendProgress;
import io.github.cbartram.stitchwren.wifi.SendResult;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Sends a design to the remembered machine and to nothing else. The device at its address must show the remembered
 * certificate, or it gets no request at all. On connections with that certificate it must then give the remembered
 * serial number before the design leaves.
 */
public final class MachineSender {
    /** The message of the refusal when another machine or device has the address. It is meant for the window. */
    public static final String OTHER_MACHINE =
            "Another machine or device is at the address of your machine now. Nothing was sent to it.";

    private final Function<CertificateMemory, MachineClient> clients;

    public MachineSender() {
        this(MachineClient::new);
    }

    /** For tests, which talk to a machine on this computer. */
    public MachineSender(Function<CertificateMemory, MachineClient> clients) {
        this.clients = clients;
    }

    /**
     * How a send ended.
     *
     * @param searchAgain whether the machine may be elsewhere or may have changed, so that "Find my machine" helps
     */
    public record Delivery(SendResult result, boolean searchAgain) {
    }

    /** The same without progress. */
    public Delivery send(RememberedMachine machine, Prepared design) {
        return send(machine, design, SendProgress.NONE);
    }

    /** Blocks until it is done. It never tries twice. */
    public Delivery send(RememberedMachine machine, Prepared design, SendProgress progress) {
        AtomicBoolean other = new AtomicBoolean();
        SendResult result = clients.apply(only(machine.fingerprint())).send(machine.address(), design, null, info -> {
            if (isTheOne(machine, info)) {
                return Optional.empty();
            }
            other.set(true);
            return Optional.of(new Failure.Refused(OTHER_MACHINE));
        }, progress);
        boolean searchAgain = other.get() || result instanceof SendResult.NotSent(Failure failure)
                && (failure instanceof Failure.NotReached || failure instanceof Failure.NotABrotherMachine
                || failure instanceof Failure.CertificateChanged);
        return new Delivery(result, searchAgain);
    }

    private static boolean isTheOne(RememberedMachine machine, MachineInfo info) {
        return machine.serial().isEmpty()
                ? info.serial().isEmpty() && RememberedMachine.shorten(info.model()).equals(machine.model())
                : RememberedMachine.shorten(info.serial()).equals(machine.serial());
    }

    private static CertificateMemory only(String fingerprint) {
        return new CertificateMemory() {
            @Override
            public Optional<String> recall(String address) {
                return Optional.of(fingerprint);
            }

            @Override
            public void remember(String address, String seen) {
                // Only picking the machine again changes its certificate.
            }
        };
    }
}
