// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.formats.pes.PesForm;
import java.nio.file.Path;
import java.util.List;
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

    @CommandLine.Mixin
    private MachineOption machine;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() throws Exception {
        DecodedDesign design = DesignFiles.read(from);
        DesignCodec codec = DesignFiles.codecFor(to);
        if (codec instanceof PesCodec) {
            codec = new PesCodec(pesForm);
        }
        List<Finding> findings = DesignFiles.write(to, design.plan(), codec,
                name != null ? name : DesignFiles.baseName(to), machine.profile());
        boolean failed = PlanValidator.hasErrors(findings);
        var out = spec.commandLine().getOut();
        out.println(failed ? "Nothing was written." : "Wrote " + to);
        ValidateCommand.print(out, findings);
        design.warnings().forEach(warning -> out.println("         note: " + warning));
        return failed ? CommandLine.ExitCode.SOFTWARE : CommandLine.ExitCode.OK;
    }
}
