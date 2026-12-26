// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.SafeNames;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;

@CommandLine.Command(name = "validate", mixinStandardHelpOptions = true,
        description = "Checks whether a machine can sew the designs. The exit code is 1 when one of them has an error.")
final class ValidateCommand implements Callable<Integer> {
    @CommandLine.Parameters(arity = "1..*", paramLabel = "FILE")
    private List<Path> files;

    @CommandLine.Mixin
    private MachineOption machine;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() {
        MachineProfile profile = machine.profile();
        boolean allGood = true;
        for (Path file : files) {
            allGood &= validate(file, profile);
        }
        return allGood ? CommandLine.ExitCode.OK : CommandLine.ExitCode.SOFTWARE;
    }

    private boolean validate(Path file, MachineProfile profile) {
        PrintWriter out = spec.commandLine().getOut();
        try {
            DecodedDesign design = DesignFiles.read(file);
            List<Finding> findings = PlanValidator.validate(design.plan(), profile);
            boolean good = !PlanValidator.hasErrors(findings);
            out.println((good ? "OK     " : "ERROR  ") + file.getFileName());
            print(out, findings);
            SafeNames.check(DesignFiles.baseName(file), profile).ifPresent(finding -> printName(out, finding));
            design.warnings().forEach(warning -> out.println("         note: " + warning));
            return good;
        } catch (IOException | DesignFormatException e) {
            out.println("ERROR  " + file.getFileName());
            out.println("         " + e.getMessage());
            return false;
        }
    }

    static void print(PrintWriter out, List<Finding> findings) {
        findings.forEach(finding -> {
            out.println("         " + finding.code() + ": " + finding.message());
            finding.fix().ifPresent(fix -> printOffer(out, fix.label()));
        });
    }

    /** A name is not part of the plan, so its finding holds no fix, and {@code convert --fix} renames the file. */
    static void printName(PrintWriter out, Finding finding) {
        print(out, List.of(finding));
        printOffer(out, "Use a safe name");
    }

    private static void printOffer(PrintWriter out, String label) {
        out.println("           offered fix, applied by convert --fix: " + label);
    }
}
