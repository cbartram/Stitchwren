// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.SafeNames;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.wifi.Certificate;
import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.FileCertificateMemory;
import io.github.cbartram.stitchwren.wifi.MachineClient;
import io.github.cbartram.stitchwren.wifi.MachineInfo;
import io.github.cbartram.stitchwren.wifi.MachineStatus;
import io.github.cbartram.stitchwren.wifi.Reply;
import io.github.cbartram.stitchwren.wifi.SendResult;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.concurrent.Callable;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import picocli.CommandLine;

/**
 * Talks to a Brother machine in the home network.
 */
@CommandLine.Command(name = "machine", mixinStandardHelpOptions = true,
        description = "Talks to a Brother machine in your own network.",
        footer = {"", "Exit codes: 0 done, 1 the design or the file has an error, 2 wrong command,",
            "3 address not in a home network, 4 machine not reached, 5 answer not understood,",
            "6 certificate changed, 7 the machine can't take it, 8 nobody knows whether it arrived,",
            "9 something on this computer is in the way."})
final class MachineCommand implements Callable<Integer> {
    static final int DESIGN_ERROR = 1;
    static final int ADDRESS_REFUSED = 3;
    static final int NOT_REACHED = 4;
    static final int NOT_UNDERSTOOD = 5;
    static final int CERTIFICATE_CHANGED = 6;
    static final int NOT_TAKEN = 7;
    static final int UNCERTAIN = 8;
    static final int THIS_COMPUTER = 9;

    private static final Pattern FINGERPRINT = Pattern.compile("[0-9a-fA-F]{64}");

    private final Supplier<MachineClient> clients;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    MachineCommand(Supplier<MachineClient> clients) {
        this.clients = clients;
    }

    /** The client of a person, who keeps the certificates in their home folder. */
    static MachineClient homeClient() {
        return new MachineClient(new FileCertificateMemory(
                Path.of(System.getProperty("user.home"), ".stitchwren", "machine-certificates.properties")));
    }

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getOut());
        return CommandLine.ExitCode.USAGE;
    }

    @CommandLine.Command(name = "info", mixinStandardHelpOptions = true,
            description = "Asks a machine who it is: model, firmware and sewing field.")
    int info(@CommandLine.Parameters(paramLabel = "ADDRESS",
                    description = "The address that the machine shows, such as 192.168.1.50") String address,
            @CommandLine.Option(names = "--verbose", description = "Prints the whole exchange") boolean verbose) {
        PrintWriter out = spec.commandLine().getOut();
        return switch (client(verbose).info(address)) {
            case Reply.Failed<MachineInfo>(Failure failure) -> explain(failure, verbose, false);
            case Reply.Answered<MachineInfo>(MachineInfo info, Certificate certificate) -> {
                line(out, "Model number", info.model());
                line(out, "Firmware", info.firmware());
                line(out, "Name", hidden(info.name()));
                line(out, "Serial number", hidden(info.serial()));
                line(out, "Machine id", hidden(info.machineId()));
                line(out, "Sewing field", field(info.fieldWidth(), info.fieldHeight()));
                line(out, "Largest file", bytes(info.largestFile()));
                line(out, "Takes designs", "yes");
                certificate(out, certificate);
                out.println("Serial numbers and names are hidden, so the whole output can be shared.");
                yield CommandLine.ExitCode.OK;
            }
        };
    }

    @CommandLine.Command(name = "status", mixinStandardHelpOptions = true,
            description = "Asks a machine how much room it has and which designs it holds.")
    int status(@CommandLine.Parameters(paramLabel = "ADDRESS",
                    description = "The address that the machine shows") String address,
            @CommandLine.Option(names = "--verbose", description = "Prints the whole exchange") boolean verbose) {
        PrintWriter out = spec.commandLine().getOut();
        return switch (client(verbose).status(address)) {
            case Reply.Failed<MachineStatus>(Failure failure) -> explain(failure, verbose, false);
            case Reply.Answered<MachineStatus>(MachineStatus status, Certificate certificate) -> {
                line(out, "Free room", bytes(status.freeBytes()));
                line(out, "Whole memory", bytes(status.totalBytes()));
                line(out, "Designs", String.valueOf(status.designs().size()));
                status.designs().forEach(name -> out.println("  " + name));
                line(out, "Question form", status.form() == MachineStatus.RequestForm.FORM
                        ? "form encoded" : "multipart (the machine answered 500 to the form encoded one)");
                certificate(out, certificate);
                yield CommandLine.ExitCode.OK;
            }
        };
    }

    @CommandLine.Command(name = "send", mixinStandardHelpOptions = true,
            description = "Checks a design as for saving it, and sends it to a machine.")
    int send(@CommandLine.Parameters(index = "0", paramLabel = "ADDRESS",
                    description = "The address that the machine shows") String address,
            @CommandLine.Parameters(index = "1", paramLabel = "FILE", description = "A .pes or .dst design") Path file,
            @CommandLine.Option(names = "--accept-certificate", paramLabel = "FINGERPRINT",
                    description = "Sends although the machine shows this new certificate") String accepted,
            @CommandLine.Option(names = "--verbose", description = "Prints the whole exchange") boolean verbose,
            @CommandLine.Mixin MachineOption machine) throws IOException, DesignFormatException {
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();
        String allowed = accepted == null ? null : accepted.replace(":", "").strip();
        if (allowed != null && !FINGERPRINT.matcher(allowed).matches()) {
            err.println("The value of --accept-certificate is wrong. It has to be the 64 digits and letters that a "
                    + "stopped send shows. Nothing was sent.");
            return CommandLine.ExitCode.USAGE;
        }
        if (Files.isDirectory(file)) {
            err.println(file + " is a folder, not a design file. Nothing was sent.");
            return DESIGN_ERROR;
        }
        Prepared design = prepare(out, file, machine.profile());
        if (!design.canBeSaved()) {
            out.println("Nothing was sent.");
            return DESIGN_ERROR;
        }
        out.println("Sending " + design.fileName() + " (" + bytes(OptionalLong.of(design.checkedBytes().length))
                + ") to " + address + ". This can take two minutes.");
        if (!Arrays.equals(Files.readAllBytes(file), design.checkedBytes())) {
            out.println("These are not the bytes of the file, which has "
                    + bytes(OptionalLong.of(Files.size(file))) + ". Stitchwren writes the design again, as it does "
                    + "for saving, and checks that it reads back the same. Other things in the file may be left out.");
        }
        out.flush();
        return switch (client(verbose).send(address, design, allowed)) {
            case SendResult.NotSent(Failure failure) -> {
                spec.commandLine().getErr().println("The design was NOT sent.");
                yield explain(failure, verbose, allowed != null);
            }
            case SendResult.Uncertain(String detail, var _) -> {
                spec.commandLine().getErr().println("Nobody knows whether the design arrived: " + detail + ".\n"
                        + "Look at the machine before you send it again. Stitchwren did not send it a second time.");
                yield UNCERTAIN;
            }
            case SendResult.Accepted(var storedAs, Certificate certificate) -> {
                out.println("The machine accepted the design. It can't be read back, so it was not compared.");
                out.println(storedAs.map(name -> "Its name on the machine: " + name)
                        .orElse("The name that the machine gave it couldn't be told."));
                out.println("""
                        Where to find it: ZigZag, another open project, reports that the design is in a pocket for WiFi \
                        (press the pocket key, then the WiFi icon) and is gone after the machine is switched off. \
                        Nobody has confirmed this for the SE700.""");
                if (allowed != null && !allowed.equalsIgnoreCase(certificate.fingerprint())) {
                    out.println("Note: the value of --accept-certificate is not the certificate of this machine. "
                            + "It wasn't needed, since nothing else was remembered for this address.");
                }
                certificate(out, certificate);
                yield CommandLine.ExitCode.OK;
            }
        };
    }

    private static Prepared prepare(PrintWriter out, Path file, MachineProfile profile)
            throws IOException, DesignFormatException {
        DecodedDesign design = DesignFiles.read(file);
        design.warnings().forEach(warning -> out.println("note: " + warning));
        String name = SafeNames.clean(DesignFiles.baseName(file), profile, List.of());
        Prepared prepared = DesignFiles.prepare(design.plan(), DesignFiles.codecFor(file), name, profile,
                LengthText.MILLIMETERS);
        out.println((prepared.canBeSaved() ? "OK     " : "ERROR  ") + file.getFileName() + ", checked for "
                + profile.name());
        ValidateCommand.print(out, prepared.findings());
        return prepared;
    }

    private MachineClient client(boolean verbose) {
        PrintWriter out = spec.commandLine().getOut();
        MachineClient client = clients.get().withAddressNotice(address -> {
            out.println("Contacting " + address);
            out.flush();
        });
        if (!verbose) {
            return client;
        }
        return client.withTrace(text -> {
            out.println(text);
            out.flush();
        });
    }

    private int explain(Failure failure, boolean verbose, boolean accepted) {
        PrintWriter err = spec.commandLine().getErr();
        err.println(failure.message());
        return switch (failure) {
            case Failure.DesignHasErrors _ -> DESIGN_ERROR;
            case Failure.AddressRefused _ -> ADDRESS_REFUSED;
            case Failure.NotReached _ -> {
                err.println("""
                        Check that the machine is on and awake, and that the address is the one that it shows \
                        in its wireless LAN settings.
                        The machine and this computer have to be in the same network. The machine only uses 2.4 GHz.
                        On a Mac, allow your terminal under System Settings, Privacy & Security, Local Network.""");
                yield NOT_REACHED;
            }
            case Failure.NotABrotherMachine _, Failure.BadAnswer _ -> notUnderstood(err, verbose, NOT_UNDERSTOOD);
            case Failure.Refused _ -> notUnderstood(err, verbose, NOT_TAKEN);
            case Failure.NoRoom _, Failure.TooLarge _, Failure.FieldTooSmall _ -> NOT_TAKEN;
            case Failure.CertificateChanged(Certificate certificate) -> {
                if (accepted) {
                    err.println("The value of --accept-certificate is not the certificate that the machine shows.");
                }
                err.println("Remembered: " + certificate.previous().orElse(""));
                err.println("Shown now:  " + certificate.fingerprint());
                err.println("If you know why, for example after a reset or an update of the machine, send again with"
                        + "\n  --accept-certificate " + certificate.fingerprint());
                yield CERTIFICATE_CHANGED;
            }
            case Failure.EncryptionUnavailable _, Failure.MemoryUnusable _ -> THIS_COMPUTER;
        };
    }

    private static int notUnderstood(PrintWriter err, boolean verbose, int code) {
        if (!verbose) {
            err.println("Run it again with --verbose and keep what it prints.");
        }
        return code;
    }

    private static String hidden(String value) {
        return value.isEmpty() ? "" : "(hidden, " + value.codePointCount(0, value.length()) + " characters)";
    }

    private static void certificate(PrintWriter out, Certificate certificate) {
        String seen = switch (certificate.seen()) {
            case FIRST_TIME -> "seen for the first time, now remembered";
            case UNCHANGED -> "the same as before";
            case ACCEPTED -> "new, allowed by you and now remembered";
            case NOT_REMEMBERED -> "couldn't be saved, so a change won't be noticed";
            case CHANGED -> "NOT the same as before";
        };
        line(out, "Certificate", seen);
        if (certificate.seen() == Certificate.Seen.CHANGED) {
            out.println("WARNING: the device at this address shows another certificate than before. It may be another "
                    + "device, or the machine was reset or updated.\nmachine send stops until you allow it with "
                    + "--accept-certificate " + certificate.fingerprint());
        }
    }

    private static void line(PrintWriter out, String label, String value) {
        out.println(String.format("%-16s%s", label, value.isEmpty() ? "not said" : value));
    }

    private static String field(OptionalDouble width, OptionalDouble height) {
        return width.isPresent() && height.isPresent()
                ? String.format(Locale.ROOT, "%.1f x %.1f mm", width.getAsDouble(), height.getAsDouble())
                : "";
    }

    private static String bytes(OptionalLong bytes) {
        return bytes.isPresent() ? String.format(Locale.ROOT, "%,d bytes", bytes.getAsLong()) : "";
    }
}
