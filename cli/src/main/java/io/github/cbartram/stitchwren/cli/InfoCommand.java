// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.Callable;
import picocli.CommandLine;

@CommandLine.Command(name = "info", mixinStandardHelpOptions = true,
        description = "Shows size, stitches and thread colors.")
final class InfoCommand implements Callable<Integer> {
    private static final double MM_PER_INCH = 25.4;

    @CommandLine.Parameters(paramLabel = "FILE")
    private Path file;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() throws Exception {
        DecodedDesign design = DesignFiles.read(file);
        StitchPlan plan = design.plan();
        PrintWriter out = spec.commandLine().getOut();
        out.printf("Name            %s%n", design.name().isEmpty() ? "(none)" : design.name());
        plan.bounds().ifPresent(bounds -> {
            out.printf(Locale.ROOT, "Size            %.1f x %.1f mm (%.2f x %.2f in)%n", bounds.width(),
                    bounds.height(), bounds.width() / MM_PER_INCH, bounds.height() / MM_PER_INCH);
            out.printf(Locale.ROOT, "Position        x %.1f to %.1f, y %.1f to %.1f mm from the center%n",
                    bounds.minX(), bounds.maxX(), bounds.minY(), bounds.maxY());
        });
        out.printf(Locale.ROOT, "Stitches        %,d%n", plan.stitchCount());
        out.printf(Locale.ROOT, "Jumps           %,d%n", count(plan, Command.Jump.class));
        out.printf(Locale.ROOT, "Trims           %,d%n", count(plan, Command.Trim.class));
        out.printf("Thread changes  %d%n", plan.threadChanges());
        for (int i = 0; i < plan.blocks().size(); i++) {
            StitchBlock block = plan.blocks().get(i);
            out.printf(Locale.ROOT, "  %3d. %s %-18s %,7d stitches%n", i + 1, block.thread().hex(),
                    block.thread().name(), block.stitchCount());
        }
        design.warnings().forEach(warning -> out.println("Note: " + warning));
        return CommandLine.ExitCode.OK;
    }

    private static long count(StitchPlan plan, Class<? extends Command> type) {
        return plan.blocks().stream().flatMap(block -> block.commands().stream()).filter(type::isInstance).count();
    }
}
