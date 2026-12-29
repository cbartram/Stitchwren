// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.rules.LongStitches;
import io.github.cbartram.stitchwren.engine.rules.ShortStitches;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import io.github.cbartram.stitchwren.engine.rules.ThreadBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Checks a plan against a machine before anything is written.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PlanValidator {
    /** Checks the plan, with lengths in millimeters in the messages. */
    public static List<Finding> validate(StitchPlan plan, MachineProfile machine) {
        return validate(plan, machine, LengthText.MILLIMETERS);
    }

    public static List<Finding> validate(StitchPlan plan, MachineProfile machine, LengthText lengths) {
        Optional<HoopFit.Area> sewn = HoopFit.sewn(plan);
        if (sewn.isEmpty()) {
            return List.of(new Finding(Severity.ERROR, "EMPTY",
                    "The design has no stitches, so the machine would sew nothing."));
        }
        List<Finding> findings = new ArrayList<>();
        if (!HoopFit.inside(plan, machine)) {
            findings.add(outsideField(plan, sewn.get(), machine, lengths));
        }
        if (plan.stitchCount() > machine.maxStitches()) {
            findings.add(new Finding(Severity.ERROR, "TOO_MANY_STITCHES", text(
                    "The design has %,d stitches, and the %s takes at most %,d. Use a design with fewer stitches, "
                            + "or split this one in two with the program that made it and sew one after the other.",
                    plan.stitchCount(), machine.name(), machine.maxStitches())));
        }
        checkStitches(plan, machine, lengths, findings);
        long emptyBlocks = ThreadBlocks.countEmpty(plan);
        if (emptyBlocks > 0) {
            String message = emptyBlocks == 1
                    ? "1 part sews nothing, but the machine will still stop for it."
                    : text("%,d parts sew nothing, but the machine will still stop for them.", emptyBlocks);
            findings.add(new Finding(Severity.WARNING, "EMPTY_BLOCK", message,
                    Optional.of(Fix.of(new Correction.RemoveEmptyParts()))));
        }
        return List.copyOf(findings);
    }

    public static boolean hasErrors(List<Finding> findings) {
        return findings.stream().anyMatch(finding -> finding.severity() == Severity.ERROR);
    }

    private static void checkStitches(StitchPlan plan, MachineProfile machine, LengthText lengths,
                                      List<Finding> findings) {
        int longStitches = LongStitches.count(plan);
        if (longStitches > 0) {
            Optional<Fix> split = LongStitches.countAfterSplit(plan) <= machine.maxStitches()
                    ? Optional.of(Fix.of(new Correction.SplitLongStitches()))
                    : Optional.empty();
            String message = longStitches == 1
                    ? text("1 stitch is longer than %s. It can snag or pull the fabric.",
                            lengths.stitch(StartingValues.LONG_STITCH_MM))
                    : text("%,d stitches are longer than %s. They can snag or pull the fabric.",
                            longStitches, lengths.stitch(StartingValues.LONG_STITCH_MM));
            findings.add(new Finding(Severity.WARNING, "LONG_STITCH", message, split));
        }
        int shortStitches = ShortStitches.count(plan);
        if (shortStitches > 0) {
            findings.add(new Finding(Severity.WARNING, "SHORT_STITCH", text(
                    "%,d stitches shorter than %s are bunched together. The thread can knot or break there.",
                    shortStitches, lengths.stitch(StartingValues.SHORT_STITCH_MM)),
                    // Short stitches of a lock stay, so there may be nothing to merge.
                    ShortStitches.merge(plan).equals(plan)
                            ? Optional.empty()
                            : Optional.of(Fix.of(new Correction.MergeShortStitches()))));
        }
    }

    private static Finding outsideField(StitchPlan plan, HoopFit.Area sewn, MachineProfile machine,
                                        LengthText lengths) {
        double width = sewn.width() / 10.0;
        double height = sewn.height() / 10.0;
        boolean tooBig = width > machine.fieldWidthMm() || height > machine.fieldHeightMm();
        String problem;
        if (tooBig) {
            problem = text("The design is %s, too big for the %s field of the %s.", lengths.size(width, height),
                    lengths.field(machine.fieldWidthMm(), machine.fieldHeightMm()), machine.name());
        } else if (2 * Math.max(-sewn.minX(), sewn.maxX()) > Math.round(machine.fieldWidthMm() * 10)
                || 2 * Math.max(-sewn.minY(), sewn.maxY()) > Math.round(machine.fieldHeightMm() * 10)) {
            problem = "The design would fit, but it sits too far from the center of the hoop.";
        } else {
            problem = "The design fits, but it moves to a place outside the hoop.";
        }
        Optional<HoopFit.Fitted> fitted = HoopFit.fit(plan, machine);
        if (fitted.isEmpty()) {
            return new Finding(Severity.ERROR, "OUTSIDE_FIELD", problem + text(
                    " Moving it, or shrinking it by up to %.0f %%, isn't enough, so it can't be sewn on this machine.",
                    (1 - StartingValues.SMALLEST_SHRINK_SCALE) * 100));
        }
        double scale = fitted.get().scale();
        String outcome;
        if (scale == 1) {
            outcome = " Centering it makes it fit.";
        } else {
            long percent = (long) Math.ceil((1 - scale) * 100);
            outcome = " Shrinking it by about " + percent + " % makes it fit. The smaller copy keeps every stitch, so "
                    + "it gets denser and stiffer.";
        }
        Fix fix = Fix.of(new Correction.FitInField(machine.fieldWidthMm(), machine.fieldHeightMm(), scale < 1));
        return new Finding(Severity.ERROR, "OUTSIDE_FIELD", problem + outcome, Optional.of(fix));
    }

    private static String text(String format, Object... values) {
        return String.format(Locale.ROOT, format, values);
    }
}
