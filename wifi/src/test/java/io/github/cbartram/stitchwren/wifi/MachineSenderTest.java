// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.wifi.FakeMachine.Behavior;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Step;
import io.github.cbartram.stitchwren.wifi.search.FoundMachine;
import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The remembered machine is at a home address, and every connection to it ends at the fake one on this computer. */
@Timeout(30)
class MachineSenderTest {
    private static final String ADDRESS = "192.168.1.50";

    private final FakeMachine machine = new FakeMachine();
    private final MachineSender sender = new MachineSender(memory -> new MachineClient(memory,
            new MachineClient.Network(host -> new InetAddress[] {InetAddress.ofLiteral(FakeMachine.ADDRESS)},
                    InetAddress::isLoopbackAddress, machine.port())));

    @AfterEach
    void stop() throws IOException {
        machine.close();
    }

    private RememberedMachine remembered(String serial, String fingerprint) {
        return new RememberedMachine(ADDRESS, serial, "Fake", "56", fingerprint, OptionalDouble.of(100),
                OptionalDouble.of(100));
    }

    private String fingerprint() {
        var answered = (Reply.Answered<MachineInfo>) machine.client(FakeMachine.memory()).info(FakeMachine.ADDRESS);
        return answered.certificate().fingerprint();
    }

    @Test
    void theRememberedMachineGetsTheDesign() {
        var delivery = sender.send(remembered("FAKE0001", fingerprint()), Designs.good());

        assertThat(delivery.result()).isInstanceOf(SendResult.Accepted.class);
        assertThat(delivery.searchAgain()).isFalse();
        assertThat(machine.designs()).hasSize(1);
    }

    @Test
    void theSecondFormAndTheProgressWorkThroughTheSender() {
        String print = fingerprint();
        machine.multipartOnly();
        int before = machine.connections();
        List<String> calls = new ArrayList<>();

        var delivery = sender.send(remembered("FAKE0001", print), Designs.good(), new SendProgress() {
            @Override
            public void asking() {
                calls.add("asking");
            }

            @Override
            public void sending(long sent, long total) {
                if (sent == 0) {
                    calls.add("sending");
                }
            }

            @Override
            public void waiting() {
                calls.add("waiting");
            }
        });

        assertThat(delivery.result()).isInstanceOf(SendResult.Accepted.class);
        assertThat(calls).containsExactly("asking", "sending", "waiting");
        assertThat(machine.designs()).hasSize(1);
        assertThat(machine.uploadsBegun()).isEqualTo(1);
        // Info, the status in both forms, the design, and the status for its name.
        assertThat(machine.connections() - before).isEqualTo(5);
    }

    @Test
    void anotherMachineAtTheAddressGetsNoDesign() {
        var delivery = sender.send(remembered("OTHER999", fingerprint()), Designs.good());

        assertThat(delivery.result()).isInstanceOf(SendResult.NotSent.class);
        assertThat(delivery.searchAgain()).isTrue();
        assertThat(machine.designs()).isEmpty();
        assertThat(machine.requests()).noneMatch(request -> request.head().startsWith("POST"));
    }

    @Test
    void aDeviceWithAnotherCertificateGetsNoRequestAtAll() {
        var delivery = sender.send(remembered("FAKE0001", "0".repeat(64)), Designs.good());

        assertThat(delivery.result()).isInstanceOfSatisfying(SendResult.NotSent.class,
                not -> assertThat(not.failure()).isInstanceOf(Failure.CertificateChanged.class));
        assertThat(delivery.searchAgain()).isTrue();
        assertThat(machine.requests()).isEmpty();
    }

    @Test
    void aMachineWithoutASerialNumberDoesntStandInForOneWithIt() {
        String print = fingerprint();

        assertThat(sender.send(remembered("", print), Designs.good()).searchAgain()).isTrue();
        assertThat(machine.designs()).isEmpty();

        machine.info("""
                {"model":56,"apis":{"pedxml":{"version":1}},"features":{"embwidth":1000,"embheight":1000}}""");
        assertThat(sender.send(remembered("", print), Designs.good()).result())
                .isInstanceOf(SendResult.Accepted.class);
    }

    @Test
    void aLongSerialNumberIsStillTheSameMachine() {
        // Each of these counts as one sign and takes two places in a Java string.
        String serial = "\ud83e\uddf5".repeat(100);
        machine.info("{\"model\":56,\"serial\":\"" + serial + "\",\"apis\":{\"pedxml\":{\"version\":1}},"
                + "\"features\":{\"embwidth\":1000,\"embheight\":1000}}");
        var answered = (Reply.Answered<MachineInfo>) machine.client(FakeMachine.memory()).info(FakeMachine.ADDRESS);
        var remembered = RememberedMachine.of(new FoundMachine(ADDRESS, answered.value().serial(), "Fake", "56",
                answered.certificate().fingerprint(), OptionalDouble.of(100), OptionalDouble.of(100)));

        assertThat(sender.send(remembered, Designs.good()).result()).isInstanceOf(SendResult.Accepted.class);
    }

    @Test
    void interruptingAQuestionClosesItsConnection() throws Exception {
        machine.on(Step.INFO, Behavior.SILENT);
        var ended = new CompletableFuture<Reply<MachineInfo>>();
        Thread thread = Thread.ofVirtual().start(
                () -> ended.complete(machine.client(FakeMachine.memory()).info(FakeMachine.ADDRESS)));
        while (machine.requests().isEmpty()) {
            Thread.sleep(10);
        }

        thread.interrupt();

        // Far sooner than the 25 seconds that an answer may take.
        assertThat(ended.get(5, TimeUnit.SECONDS)).isInstanceOf(Reply.Failed.class);
    }
}
