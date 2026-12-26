// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli.sewtest;

import io.github.cbartram.stitchwren.cli.MachineOption;
import io.github.cbartram.stitchwren.cli.Pictures;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;

@CommandLine.Command(name = "sewtest", mixinStandardHelpOptions = true,
        description = "Writes the test files for docs/sewing-checklist.md, with a picture of each.")
public final class SewTestCommand implements Callable<Integer> {
    private static final double PICTURE_SCALE = 8;

    @CommandLine.Option(names = "--out", required = true, paramLabel = "DIR",
            description = "Where to put the files. The pictures go into a folder below it")
    private Path directory;

    @CommandLine.Mixin
    private MachineOption machine;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() throws Exception {
        MachineProfile profile = machine.profile();
        Path pictures = Files.createDirectories(directory.resolve("pictures"));
        for (SewTest test : SewTest.all()) {
            Path file = directory.resolve(test.name() + "." + test.extension());
            List<Finding> findings = DesignFiles.write(file, test.plan(), test.codec(), test.name(), profile);
            if (!findings.isEmpty()) {
                throw new IOException(test.name() + " has a problem: " + findings);
            }
            // The picture comes from the finished file, so it shows what is really in there.
            Pictures.write(pictures.resolve(test.name() + ".png"), DesignFiles.read(file).plan(),
                    MachineOption.field(profile), PICTURE_SCALE, true);
            spec.commandLine().getOut().println("Wrote " + file);
        }
        return CommandLine.ExitCode.OK;
    }
}
