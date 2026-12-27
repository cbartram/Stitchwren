// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.cli.sewtest.SewTestCommand;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.wifi.MachineClient;
import java.nio.file.NoSuchFileException;
import java.util.function.Supplier;
import picocli.CommandLine;

/**
 * The command line tool.
 */
@CommandLine.Command(name = "stitchwren", mixinStandardHelpOptions = true, versionProvider = BuildVersion.class,
        description = "Inspects, converts and checks embroidery files.",
        subcommands = {InfoCommand.class, RenderCommand.class, ConvertCommand.class, ValidateCommand.class,
            SewTestCommand.class})
public final class StitchwrenCli {
    public static void main(String[] args) {
        System.exit(commandLine().execute(args));
    }

    static CommandLine commandLine() {
        return commandLine(MachineCommand::homeClient);
    }

    static CommandLine commandLine(Supplier<MachineClient> machines) {
        return new CommandLine(new StitchwrenCli())
                .addSubcommand(new MachineCommand(machines))
                .setExecutionExceptionHandler((e, commandLine, _) -> {
                    commandLine.getErr().println(describe(e));
                    return CommandLine.ExitCode.SOFTWARE;
                });
    }

    private static String describe(Exception e) {
        return switch (e) {
            case DesignFormatException format -> format.getMessage() + " (at byte " + format.offset() + ")";
            case NoSuchFileException missing -> "There is no file " + missing.getFile();
            default -> e.getMessage() == null ? e.toString() : e.getMessage();
        };
    }
}
