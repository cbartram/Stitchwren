// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import static io.github.cbartram.stitchwren.wifi.FakeMachine.ADDRESS;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.wifi.CertificateMemory;
import io.github.cbartram.stitchwren.wifi.FakeMachine;
import io.github.cbartram.stitchwren.wifi.TestCertificate;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class MachineCommandTest {
    private final FakeMachine machine = new FakeMachine();
    private final CertificateMemory memory = FakeMachine.memory();

    @TempDir
    private Path directory;

    @AfterEach
    void stop() throws Exception {
        machine.close();
    }

    @Test
    void infoShowsTheMachineAndMarksWhatIsPrivate() {
        Result result = run("machine", "info", ADDRESS);

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("Model number    56", "Firmware        1.73",
                "Serial number   (hidden, 8 characters)", "Name            (hidden, 4 characters)",
                "Sewing field    100.0 x 100.0 mm").doesNotContain("FAKE0001", "Fake", "fake-id");
    }

    @Test
    void statusShowsTheRoomAndTheDesigns() {
        Result result = run("machine", "status", ADDRESS);

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("4,133,845 bytes", "  32769.PES");
    }

    @Test
    void sendSendsADesignAndVerboseShowsTheExchange() throws Exception {
        Result result = run("machine", "send", ADDRESS, design("my design!.pes", 10).toString(), "--verbose");

        assertThat(result.exitCode()).as(result.errors()).isZero();
        assertThat(machine.designs()).hasSize(1);
        assertThat(result.output()).contains("accepted", "not compared", "32770.PES", "> GET /info",
                "< HTTP/1.1 204 No Content").doesNotContain("#PES");
        assertThat(result.output()).doesNotContain("FAKE0001", "Fake\"", "fake-id");
    }

    @Test
    void saysWhenTheBytesAreNotThoseOfTheFile() throws Exception {
        Path written = design("short.pes", 10);
        byte[] longer = Arrays.copyOf(Files.readAllBytes(written), (int) Files.size(written) + 100);
        Path file = Files.write(directory.resolve("long.pes"), longer);

        assertThat(run("machine", "send", ADDRESS, file.toString()).output())
                .contains("These are not the bytes of the file, which has");
        // A PES file holds its name, so the copy keeps it.
        Path same = Files.write(Files.createDirectory(directory.resolve("copy")).resolve("long.pes"),
                machine.designs().getFirst());
        assertThat(run("machine", "send", ADDRESS, same.toString()).output())
                .doesNotContain("These are not the bytes of the file");
    }

    @Test
    void saysWhereOthersReportTheDesignAndThatNobodyConfirmedIt() throws Exception {
        assertThat(run("machine", "send", ADDRESS, design("small.pes", 10).toString()).output())
                .contains("ZigZag", "Nobody has confirmed this for the SE700");
    }

    @Test
    void aFolderIsNamedAsSuch() throws Exception {
        Path folder = Files.createDirectory(directory.resolve("x.pes"));

        Result result = run("machine", "send", ADDRESS, folder.toString());

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.errors()).contains("is a folder");
    }

    @Test
    void noRoomAndAnErrorCodeSayWhatToDo() throws Exception {
        String file = design("small.pes", 10).toString();
        machine.free(1);
        assertThat(run("machine", "send", ADDRESS, file).errors()).contains("Delete designs on the machine");
        machine.errorCode(3);
        assertThat(run("machine", "status", ADDRESS).errors()).contains("Look at the screen of the machine");
    }

    @Test
    void aWrongFingerprintIsCalledWrong() throws Exception {
        String file = design("small.pes", 10).toString();

        Result nonsense = run("machine", "send", ADDRESS, file, "--accept-certificate", "yes");
        assertThat(nonsense.exitCode()).isEqualTo(2);
        assertThat(nonsense.errors()).contains("is wrong");
        assertThat(machine.connections()).isZero();

        assertThat(run("machine", "send", ADDRESS, file, "--accept-certificate", "0".repeat(64)).output())
                .contains("is not the certificate of this machine");
        machine.certificate(TestCertificate.create());
        assertThat(run("machine", "send", ADDRESS, file, "--accept-certificate", "0".repeat(64)).errors())
                .contains("is not the certificate that the machine shows");
    }

    @Test
    void showsTheAddressThatItContactsWhenItIsWrittenOtherwise() {
        assertThat(run("machine", "status", "127.000.000.001").output()).contains("Contacting " + ADDRESS);
        assertThat(run("machine", "status", ADDRESS).output()).doesNotContain("Contacting");
    }

    @Test
    void statusSaysWhichFormOfTheQuestionWorked() {
        assertThat(run("machine", "status", ADDRESS).output()).contains("Question form   form encoded");
        machine.multipartOnly();
        assertThat(run("machine", "status", ADDRESS, "--verbose").output())
                .contains("< HTTP/1.1 500", "Content-Type:text/plain", "multipart (the machine answered 500");
    }

    @Test
    void aDesignWithAnErrorIsNotSent() throws Exception {
        Result result = run("machine", "send", ADDRESS, design("wide.pes", 60).toString());

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("OUTSIDE_FIELD", "Nothing was sent.");
        assertThat(machine.connections()).isZero();
    }

    @Test
    void aChangedCertificateIsAllowedOnlyByNamingIt() throws Exception {
        String file = design("small.pes", 10).toString();
        run("machine", "info", ADDRESS);
        machine.certificate(TestCertificate.create());

        Result refused = run("machine", "send", ADDRESS, file);
        Result allowed = run("machine", "send", ADDRESS, file, "--accept-certificate",
                machine.certificate().fingerprint());

        assertThat(refused.exitCode()).isEqualTo(MachineCommand.CERTIFICATE_CHANGED);
        assertThat(refused.errors()).contains("NOT sent",
                "--accept-certificate " + machine.certificate().fingerprint());
        assertThat(allowed.exitCode()).isZero();
        assertThat(machine.designs()).hasSize(1);
    }

    @Test
    void saysWhenNobodyKnowsWhetherTheDesignArrived() throws Exception {
        machine.on(FakeMachine.Step.UPLOAD, FakeMachine.Behavior.DROP);

        Result result = run("machine", "send", ADDRESS, design("small.pes", 10).toString());

        assertThat(result.exitCode()).isEqualTo(MachineCommand.UNCERTAIN);
        assertThat(result.errors()).contains("Nobody knows whether the design arrived", "Look at the machine");
    }

    @Test
    void anAddressOutsideTheHomeNetworkIsRefused() {
        StringWriter errors = new StringWriter();
        CommandLine real = StitchwrenCli.commandLine().setErr(new PrintWriter(errors));

        assertThat(real.execute("machine", "info", "8.8.8.8")).isEqualTo(MachineCommand.ADDRESS_REFUSED);
        assertThat(errors.toString()).contains("isn't an address in a home network");
    }

    private Path design(String name, double to) throws Exception {
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), List.of(
                new Command.Jump(new Point(-to, 0)), new Command.Stitch(new Point(-to + 5, 0)),
                new Command.Jump(new Point(to - 5, 0)), new Command.Stitch(new Point(to, 0))))));
        return Files.write(directory.resolve(name), new PesCodec().write(plan, new WriteOptions("test")));
    }

    private record Result(int exitCode, String output, String errors) {
    }

    private Result run(String... arguments) {
        StringWriter output = new StringWriter();
        StringWriter errors = new StringWriter();
        int exitCode = StitchwrenCli.commandLine(() -> machine.client(memory))
                .setOut(new PrintWriter(output, true))
                .setErr(new PrintWriter(errors, true))
                .execute(arguments);
        return new Result(exitCode, output.toString(), errors.toString());
    }
}
