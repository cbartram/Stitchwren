// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.files.DesignFiles;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine;

@CommandLine.Command(name = "render", mixinStandardHelpOptions = true, description = "Draws a design as a PNG.")
final class RenderCommand implements Callable<Integer> {
    @CommandLine.Parameters(index = "0", paramLabel = "FILE")
    private Path file;

    @CommandLine.Parameters(index = "1", arity = "0..1", paramLabel = "PNG",
            description = "Defaults to the design's name with .png, beside the design")
    private Path output;

    @CommandLine.Option(names = "--scale", defaultValue = "8", paramLabel = "PX",
            description = "Pixels per millimeter (default: ${DEFAULT-VALUE})")
    private double scale;

    @CommandLine.Option(names = "--hide-jumps", description = "Leave out the loose thread between parts")
    private boolean hideJumps;

    @CommandLine.Mixin
    private MachineOption machine;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() throws Exception {
        Path target = output != null ? output : file.resolveSibling(DesignFiles.baseName(file) + ".png");
        Pictures.write(target, DesignFiles.read(file).plan(), MachineOption.field(machine.profile()), scale,
                !hideJumps);
        spec.commandLine().getOut().println("Wrote " + target);
        return CommandLine.ExitCode.OK;
    }
}
