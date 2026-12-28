// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static io.github.cbartram.stitchwren.wifi.FakeMachine.ADDRESS;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Behavior;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Framing;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Step;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class MachineClientTest {
    private static final Timeouts SHORT =
            new Timeouts(Duration.ofSeconds(5), Duration.ofSeconds(2), Duration.ofSeconds(2));

    private final FakeMachine machine = new FakeMachine();
    private final CertificateMemory memory = FakeMachine.memory();
    private final MachineClient client = machine.client(memory);

    @AfterEach
    void stop() throws IOException {
        machine.close();
    }

    @Test
    void aDesignArrivesByteForByte() {
        Prepared design = Designs.good();

        SendResult result = client.send(ADDRESS, design);

        assertThat(result).isInstanceOfSatisfying(SendResult.Accepted.class, accepted -> {
            assertThat(accepted.storedAs()).contains("32770.PES");
            assertThat(accepted.certificate().seen()).isEqualTo(Certificate.Seen.FIRST_TIME);
        });
        assertThat(machine.designs()).containsExactly(design.checkedBytes());
        assertThat(uploads()).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(Framing.class)
    void readsWhoAMachineIsAndWhatItHolds(Framing framing) {
        machine.framing(framing);

        assertThat(client.info(ADDRESS)).isInstanceOfSatisfying(Reply.Answered.class, answered -> {
            MachineInfo info = (MachineInfo) answered.value();
            assertThat(info.firmware()).isEqualTo("1.73");
            assertThat(info.serial()).isEqualTo("FAKE0001");
            assertThat(info.fieldWidth()).hasValue(100);
            assertThat(info.largestFile()).hasValue(1_048_576);
        });
        assertThat(client.status(ADDRESS)).isInstanceOfSatisfying(Reply.Answered.class, answered -> {
            MachineStatus status = (MachineStatus) answered.value();
            assertThat(status.freeBytes()).hasValue(4_133_845);
            assertThat(status.designs()).containsExactly("32769.PES");
        });
    }

    @Test
    void acceptsAnswersThatEndWithoutEndingTheEncryption() {
        machine.abruptClose();
        for (Framing framing : Framing.values()) {
            machine.framing(framing);
            assertThat(client.status(ADDRESS)).isInstanceOf(Reply.Answered.class);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "SILENT, NotReached", "TRICKLE, NotReached", "DROP, NotABrotherMachine", "CUT_OFF, NotABrotherMachine",
        "HUGE_BODY, NotABrotherMachine", "HUGE_HEADERS, NotABrotherMachine", "GARBAGE, NotABrotherMachine",
        "OTHER_DEVICE, NotABrotherMachine", "REDIRECT, NotABrotherMachine"
    })
    void badAnswersToInfoEndTheSendBeforeTheDesignLeaves(Behavior behavior, String failure) {
        machine.on(Step.INFO, behavior);
        long start = System.nanoTime();

        SendResult result = client.withTimeouts(SHORT).send(ADDRESS, Designs.good());

        assertThat(notSent(result).getClass().getSimpleName()).isEqualTo(failure);
        assertThat(uploads()).isZero();
        assertThat(memory.recall(ADDRESS)).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(15));
    }

    @ParameterizedTest
    @CsvSource({
        "SILENT, NotReached", "TRICKLE, NotReached", "DROP, BadAnswer", "CUT_OFF, BadAnswer",
        "HUGE_BODY, BadAnswer", "FORBIDDEN, Refused", "SERVER_ERROR, Refused"
    })
    void badAnswersToStatusEndTheSendBeforeTheDesignLeaves(Behavior behavior, String failure) {
        machine.on(Step.STATUS, behavior);

        SendResult result = client.withTimeouts(SHORT).send(ADDRESS, Designs.good());

        assertThat(notSent(result).getClass().getSimpleName()).isEqualTo(failure);
        assertThat(uploads()).isZero();
    }

    @ParameterizedTest
    @EnumSource(value = Behavior.class, names = {
        "SILENT", "TRICKLE", "DROP", "DROP_IN_REQUEST", "CUT_OFF", "HUGE_BODY", "HUGE_HEADERS", "GARBAGE",
        "REDIRECT", "SERVER_ERROR", "FORBIDDEN", "REQUEST_TIMEOUT", "OK_WITHOUT_BODY", "OK_EMPTY",
        "OK_WITH_ERROR"
    })
    void nobodyKnowsAfterAnUnclearAnswerAndNothingIsSentAgain(Behavior behavior) {
        machine.on(Step.UPLOAD, behavior);

        SendResult result = client.withTimeouts(SHORT).send(ADDRESS, Designs.good());

        assertThat(result).isInstanceOf(SendResult.Uncertain.class);
        // One connection each for info, status and the design.
        assertThat(machine.connections()).isEqualTo(3);
    }

    @Test
    void anOkWithErrorCodeZeroIsAccepted() {
        machine.on(Step.UPLOAD, Behavior.OK_WITH_ZERO);

        assertThat(client.send(ADDRESS, Designs.good())).isInstanceOf(SendResult.Accepted.class);
    }

    @ParameterizedTest
    @CsvSource({"OK_WITH_ERROR, error code 5", "REQUEST_TIMEOUT, HTTP 408", "FORBIDDEN, HTTP 403"})
    void theReasonNamesWhatTheMachineSaid(Behavior behavior, String reason) {
        machine.on(Step.UPLOAD, behavior);

        assertThat(client.send(ADDRESS, Designs.good())).isInstanceOfSatisfying(SendResult.Uncertain.class,
                uncertain -> assertThat(uncertain.detail()).contains(reason));
    }

    @ParameterizedTest
    @CsvSource({"STATUS, GARBAGE", "UPLOAD, GARBAGE", "INFO, OTHER_BYTES", "UPLOAD, CUT_OFF"})
    void theTraceShowsTheBytesOfADamagedAnswer(Step step, Behavior behavior) {
        machine.on(step, behavior);
        List<String> lines = new ArrayList<>();

        client.withTimeouts(SHORT).withTrace(lines::add).send(ADDRESS, Designs.good());

        String all = String.join("\n", lines);
        assertThat(all).contains("may hold a serial number or a name")
                .contains(behavior == Behavior.CUT_OFF ? "<respose_info><respose_st" : "SSH-2.0-OpenSSH_9.6");
        assertThat(all).doesNotContain("\u001b");
    }

    @Test
    void aCertificateThatJavaCanNotReadIsSaidToBeThat() {
        var unreadable = List.of(TestCertificate.withoutIssuer(), TestCertificate.withoutSubject());
        for (TestCertificate certificate : unreadable) {
            machine.certificate(certificate);
            assertThat(client.info(ADDRESS)).isInstanceOfSatisfying(Reply.Failed.class, failed ->
                    assertThat(failed.failure().message()).contains("certificate", "can't read")
                            .doesNotContain("doesn't behave like"));
        }
    }

    @Test
    void asksTheStatusInTheOtherFormAfter500AndSendsInThatForm() {
        machine.multipartOnly();
        Prepared design = Designs.good();

        assertThat(client.status(ADDRESS)).isInstanceOfSatisfying(Reply.Answered.class, answered ->
                assertThat(((MachineStatus) answered.value()).form())
                        .isEqualTo(MachineStatus.RequestForm.MULTIPART));
        int before = machine.requests().size();
        assertThat(client.send(ADDRESS, design)).isInstanceOf(SendResult.Accepted.class);

        assertThat(machine.designs()).containsExactly(design.checkedBytes());
        // info, the form that gets 500, the other one, one design, and the name of it.
        assertThat(machine.requests().subList(before, machine.requests().size())).hasSize(5);
        assertThat(uploads()).isEqualTo(1);
    }

    @Test
    void saysWhichFormWorkedAndAsksNoMoreThanTwice() {
        assertThat(client.status(ADDRESS)).isInstanceOfSatisfying(Reply.Answered.class, answered ->
                assertThat(((MachineStatus) answered.value()).form()).isEqualTo(MachineStatus.RequestForm.FORM));
        machine.on(Step.STATUS, Behavior.SERVER_ERROR);
        int before = machine.requests().size();

        assertThat(notSent(client.send(ADDRESS, Designs.good()))).isInstanceOf(Failure.Refused.class);
        assertThat(machine.requests()).hasSize(before + 3);
        assertThat(uploads()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"200, 200, false", "1000, 1000, true", "0, 0, true", "1000, 0, true", "200, 0, false"})
    void aDesignLargerThanTheReportedFieldIsNotSent(int width, int height, boolean sent) {
        machine.info("{\"apis\":{\"pedxml\":{}},\"features\":{\"embwidth\":" + width + ",\"embheight\":"
                + height + "}}");

        SendResult result = client.send(ADDRESS, Designs.good());

        if (sent) {
            assertThat(result).isInstanceOf(SendResult.Accepted.class);
        } else {
            assertThat(notSent(result)).isInstanceOf(Failure.FieldTooSmall.class);
            assertThat(uploads()).isZero();
        }
    }

    @Test
    void tellsTheAddressWhenItIsNotWhatWasTyped() {
        List<String> told = new ArrayList<>();
        MachineClient.Network network = new MachineClient.Network(
                host -> new InetAddress[] {InetAddress.getByName(ADDRESS)}, InetAddress::isLoopbackAddress,
                machine.port());
        MachineClient named = new MachineClient(memory, network).withAddressNotice(told::add);

        named.status(ADDRESS);
        assertThat(told).isEmpty();
        named.status("machine.test");
        assertThat(told).containsExactly(ADDRESS);
    }

    @Test
    void theTraceHidesWhatCouldNameTheMachineOrItsOwner() {
        machine.info("{\"model\":56,\"version\":\"1.73\",\"serial\":\"SECRET-SERIAL\",\"name\":\"BETTY\","
                + "\"machine-id\":123456789,\"mac\":\"00:11:22\",\"apis\":{\"pedxml\":{\"version\":1}},"
                + "\"features\":{\"embwidth\":1000,\"owner\":\"CHRIS\"}}");
        List<String> lines = new ArrayList<>();

        client.withTrace(lines::add).send(ADDRESS, Designs.good());

        String all = String.join("\n", lines);
        assertThat(all).doesNotContain("SECRET-SERIAL", "BETTY", "123456789", "00:11:22", "CHRIS")
                .contains("\"serial\":\"(hidden, 13 characters)\"", "\"name\":\"(hidden, 5 characters)\"",
                        "\"model\":56", "\"version\":\"1.73\"", "\"embwidth\":1000",
                        "\"apis\":{\"pedxml\":{\"version\":1}}", "<upload_freesize>4133845</upload_freesize>",
                        "<file_name>32769.PES</file_name>", "<error_code>0</error_code>");
    }

    @Test
    void saysThatBothFormsFailedOnlyWhenTheyDid() {
        machine.on(Step.STATUS, Behavior.SERVER_ERROR);

        assertThat(notSent(client.send(ADDRESS, Designs.good())).message())
                .contains("HTTP 500", "second form", "failed too", "--verbose");
        // Info and the status in both forms.
        assertThat(machine.connections()).isEqualTo(3);
        assertThat(machine.uploadsBegun()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"SERVER_ERROR, HTTP 500", "UNAVAILABLE, HTTP 503", "BAD_REQUEST, HTTP 400", "SILENT, in time",
        "CUT_OFF, cut off", "GARBAGE, HTTP", "OK_EMPTY, error code"})
    void saysThatTheSecondFormFailedTooHoweverItDid(Behavior second, String what) {
        machine.firstStatusFormGets500();
        machine.on(Step.STATUS, second);

        assertThat(notSent(client.withTimeouts(SHORT).send(ADDRESS, Designs.good())).message())
                .contains("second form", "failed too", what, "--verbose")
                .doesNotContain("may expect");
        assertThat(machine.uploadsBegun()).isZero();
    }

    @Test
    void anUploadThatGets500IsUncertainAndSentOnce() {
        machine.multipartOnly();
        machine.on(Step.UPLOAD, Behavior.SERVER_ERROR);

        assertThat(client.send(ADDRESS, Designs.good())).isInstanceOfSatisfying(SendResult.Uncertain.class,
                uncertain -> assertThat(uncertain.detail())
                        .contains("HTTP 500", "had just answered", "--verbose")
                        .doesNotContain("form"));
        assertThat(machine.uploadsBegun()).isEqualTo(1);
        assertThat(machine.connections()).isEqualTo(4);
    }

    @Test
    void aFullMachineGetsNothing() {
        machine.free(10);

        assertThat(notSent(client.send(ADDRESS, Designs.good()))).isInstanceOf(Failure.NoRoom.class);
        assertThat(uploads()).isZero();
    }

    @Test
    void aFileLargerThanTheMachineTakesIsNotSent() {
        machine.info("{\"apis\":{\"pedxml\":{}},\"features\":{\"postsize\":10}}");

        assertThat(notSent(client.send(ADDRESS, Designs.good()))).isInstanceOf(Failure.TooLarge.class);
        assertThat(uploads()).isZero();
    }

    @Test
    void anErrorCodeIsARefusal() {
        machine.errorCode(7);

        assertThat(notSent(client.send(ADDRESS, Designs.good())).message()).contains("error code 7");
        assertThat(client.status(ADDRESS)).isInstanceOf(Reply.Failed.class);
        assertThat(uploads()).isZero();
    }

    @Test
    void aDeviceWithoutDesignTransferIsNoBrotherMachine() {
        machine.info("{\"apis\":{\"printing\":{}}}");

        assertThat(notSent(client.send(ADDRESS, Designs.good()))).isInstanceOf(Failure.NotABrotherMachine.class);
        machine.info("{\"apis\":{\"pedxml\":");
        assertThat(client.info(ADDRESS)).isInstanceOf(Reply.Failed.class);
    }

    @Test
    void aDesignWithAnErrorIsNeverConnectedFor() {
        Prepared wide = Designs.line(-60, 60);

        assertThat(wide.canBeSaved()).isFalse();
        assertThat(notSent(client.send(ADDRESS, wide))).isInstanceOf(Failure.DesignHasErrors.class);
        assertThat(machine.connections()).isZero();
    }

    @Test
    void nothingListensThere() throws IOException {
        machine.close();

        assertThat(notSent(client.send(ADDRESS, Designs.good()))).isInstanceOf(Failure.NotReached.class);
    }

    @Test
    void aDeviceThatDoesNotSpeakTlsIsNoBrotherMachine() throws IOException {
        try (ServerSocket plain = new ServerSocket(0, 5, InetAddress.getByName(ADDRESS))) {
            Thread.ofVirtual().start(() -> answerPlainly(plain));
            MachineClient other = new MachineClient(memory, network(plain.getLocalPort()));

            assertThat(other.info(ADDRESS)).isInstanceOfSatisfying(Reply.Failed.class,
                    failed -> assertThat(failed.failure()).isInstanceOf(Failure.NotABrotherMachine.class));
        }
    }

    @Test
    void aChangedCertificateStopsASendBeforeOneByteOfARequest() {
        client.send(ADDRESS, Designs.good());
        String first = machine.certificate().fingerprint();
        machine.certificate(TestCertificate.create());
        int before = machine.requests().size();

        Failure failure = notSent(client.send(ADDRESS, Designs.good()));

        assertThat(failure).isInstanceOfSatisfying(Failure.CertificateChanged.class, changed -> {
            assertThat(changed.certificate().previous()).contains(first);
            assertThat(changed.certificate().fingerprint()).isEqualTo(machine.certificate().fingerprint());
        });
        assertThat(machine.requests()).hasSize(before);
        assertThat(memory.recall(ADDRESS)).contains(first);
    }

    @Test
    void aChangedCertificateIsSaidForInfoAndStatusAndNotForgotten() {
        client.info(ADDRESS);
        String first = machine.certificate().fingerprint();
        machine.certificate(TestCertificate.create());

        for (Reply<?> reply : List.of(client.info(ADDRESS), client.status(ADDRESS))) {
            assertThat(reply).isInstanceOfSatisfying(Reply.Answered.class,
                    answered -> assertThat(answered.certificate().seen()).isEqualTo(Certificate.Seen.CHANGED));
        }
        assertThat(memory.recall(ADDRESS)).contains(first);
    }

    @Test
    void onlyTheCertificateThatThePersonAllowedGoesOn() {
        client.info(ADDRESS);
        machine.certificate(TestCertificate.create());
        String allowed = machine.certificate().fingerprint();

        assertThat(notSent(client.send(ADDRESS, Designs.good(), "0".repeat(64))))
                .isInstanceOf(Failure.CertificateChanged.class);
        assertThat(client.send(ADDRESS, Designs.good(), allowed)).isInstanceOf(SendResult.Accepted.class);
        assertThat(memory.recall(ADDRESS)).contains(allowed);
    }

    @Test
    void aCertificateThatChangesWithinASendStopsIt() {
        TestCertificate other = TestCertificate.create();
        MachineClient swapping = client.withTrace(line -> {
            if (line.startsWith("> POST")) {
                machine.certificate(other);
            }
        });

        assertThat(notSent(swapping.send(ADDRESS, Designs.good()))).isInstanceOf(Failure.CertificateChanged.class);
        assertThat(machine.designs()).isEmpty();
    }

    @Test
    void theTraceShowsTheExchangeWithoutTheDesign() {
        List<String> lines = new ArrayList<>();
        machine.files(List.of("32769\u001b[2J.PES"));

        client.withTrace(lines::add).send(ADDRESS, Designs.good());

        String all = String.join("\n", lines);
        assertThat(all).contains("> GET /info HTTP/1.1", "> User-Agent: Design Database Transfer",
                "bytes, not shown", "< HTTP/1.1 204 No Content");
        assertThat(all).doesNotContain("#PES", "\u001b", "FAKE0001", "32769");
    }

    @Test
    void neverContactsAnAddressThatIsNotAllowed() throws IOException {
        try (ServerSocket other = new ServerSocket(machine.port(), 5, InetAddress.getByName("::1"))) {
            MachineClient.Network network = new MachineClient.Network(
                    host -> new InetAddress[] {InetAddress.getByName("::1"), InetAddress.getByName(ADDRESS)},
                    address -> address.getHostAddress().equals(ADDRESS), machine.port());

            assertThat(new MachineClient(memory, network).status("machine.test")).isInstanceOf(Reply.Answered.class);
            other.setSoTimeout(200);
            assertThat(catchAccept(other)).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource({
        "8.8.8.8", "127.0.0.1", "0.0.0.0", "255.255.255.255", "224.0.0.251", "100.64.0.1", "::1", "::",
        "64:ff9b::808:808", "::ffff:8.8.8.8", "2002:808:808::1", "192.168.1.5:443", "https://192.168.1.5", "''"
    })
    void refusesAnAddressOutsideTheHomeNetwork(String address) {
        MachineClient real = new MachineClient(memory);

        assertThat(real.info(address)).isInstanceOfSatisfying(Reply.Failed.class,
                failed -> assertThat(failed.failure()).isInstanceOf(Failure.AddressRefused.class));
        assertThat(notSent(real.send(address, Designs.good()))).isInstanceOf(Failure.AddressRefused.class);
    }

    private static Optional<Socket> catchAccept(ServerSocket server) throws IOException {
        try {
            return Optional.of(server.accept());
        } catch (SocketTimeoutException e) {
            return Optional.empty();
        }
    }

    private static void answerPlainly(ServerSocket server) {
        try (Socket socket = server.accept()) {
            socket.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            socket.shutdownOutput();
            socket.getInputStream().readNBytes(100);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static MachineClient.Network network(int port) {
        return new MachineClient.Network(host -> new InetAddress[] {InetAddress.ofLiteral(host)},
                InetAddress::isLoopbackAddress, port);
    }

    private static Failure notSent(SendResult result) {
        assertThat(result).isInstanceOf(SendResult.NotSent.class);
        return ((SendResult.NotSent) result).failure();
    }

    private long uploads() {
        return machine.requests().stream()
                .filter(request -> new String(request.body(), StandardCharsets.ISO_8859_1).contains("name=\"myfile\""))
                .count();
    }
}
