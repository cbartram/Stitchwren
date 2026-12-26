// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.SafeNames;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fixes;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.formats.pes.PesForm;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine;

@CommandLine.Command(name = "convert", mixinStandardHelpOptions = true,
        description = "Converts a design. Nothing is written when the design has an error.")
final class ConvertCommand implements Callable<Integer> {
    @CommandLine.Parameters(index = "0", paramLabel = "FROM")
    private Path from;

    @CommandLine.Parameters(index = "1", paramLabel = "TO", description = "A .pes or .dst file")
    private Path to;

    @CommandLine.Option(names = "--name", paramLabel = "NAME",
            description = "The name inside the file. Defaults to the new file's name")
    private String name;

    @CommandLine.Option(names = "--pes-form", defaultValue = "SMALLEST", paramLabel = "FORM",
            description = "${COMPLETION-CANDIDATES} (default: ${DEFAULT-VALUE})")
    private PesForm pesForm;

    @CommandLine.Option(names = "--fix",
            description = "Apply the offered fixes, and give an unsafe file name a safe one")
    private boolean fix;

    @CommandLine.Mixin
    private MachineOption machine;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() throws Exception {
        DecodedDesign design = DesignFiles.read(from);
        DesignCodec codec = DesignFiles.codecFor(to) instanceof PesCodec
                ? new PesCodec(pesForm)
                : DesignFiles.codecFor(to);
        MachineProfile profile = machine.profile();
        Optional<Finding> unsafeName = SafeNames.check(DesignFiles.baseName(to), profile);
        Path target = fix ? DesignFiles.safeTarget(to, profile) : to;
        String inside = name != null ? name : DesignFiles.baseName(target);

        Fixes.Result fixed = fix
                ? Fixes.applyAll(design.plan(), plan -> DesignFiles.check(plan, codec, inside, profile))
                : new Fixes.Result(design.plan(), List.of());
        List<Finding> findings = DesignFiles.write(target, fixed.plan(), codec, inside, profile);
        boolean failed = PlanValidator.hasErrors(findings);

        PrintWriter out = spec.commandLine().getOut();
        out.println(failed ? "Nothing was written." : "Wrote " + target);
        if (!failed) {
            fixed.applied().forEach(applied -> out.println(
                    "         fixed " + applied.finding().code() + ": " + applied.outcome()));
        }
        unsafeName.ifPresent(finding -> {
            if (!failed && !target.equals(to)) {
                out.println("         fixed " + finding.code() + ": Saved as " + target.getFileName());
            } else {
                ValidateCommand.printName(out, finding);
            }
        });
        ValidateCommand.print(out, findings);
        design.warnings().forEach(warning -> out.println("         note: " + warning));
        return failed ? CommandLine.ExitCode.SOFTWARE : CommandLine.ExitCode.OK;
    }
}
