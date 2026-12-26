// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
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
    /** A starting value, to be tuned with sew outs. */
    private static final double LONG_STITCH_MM = 12.1;

    public static List<Finding> validate(StitchPlan plan, MachineProfile machine) {
        Optional<Bounds> bounds = plan.bounds();
        if (bounds.isEmpty()) {
            return List.of(new Finding(Severity.ERROR, "EMPTY", "The design has no stitches."));
        }
        List<Finding> findings = new ArrayList<>();
        checkField(bounds.get(), machine, findings);
        if (findings.isEmpty() && jumpsOutside(plan, machine)) {
            findings.add(new Finding(Severity.ERROR, "OUTSIDE_FIELD",
                    "The design fits, but it jumps to a place outside the hoop."));
        }
        if (plan.stitchCount() > machine.maxStitches()) {
            findings.add(new Finding(Severity.ERROR, "TOO_MANY_STITCHES", text(
                    "The design has %,d stitches, and the %s takes at most %,d.",
                    plan.stitchCount(), machine.name(), machine.maxStitches())));
        }
        int longStitches = countLongStitches(plan);
        if (longStitches > 0) {
            findings.add(new Finding(Severity.WARNING, "LONG_STITCH", text(
                    "%,d stitches are longer than %.1f mm. They can snag or pull the fabric.",
                    longStitches, LONG_STITCH_MM)));
        }
        long emptyBlocks = plan.blocks().stream().filter(block -> block.stitchCount() == 0).count();
        if (emptyBlocks > 0) {
            findings.add(new Finding(Severity.WARNING, "EMPTY_BLOCK", text(
                    "%,d thread colors sew nothing, but the machine will still stop for them.", emptyBlocks)));
        }
        return List.copyOf(findings);
    }

    public static boolean hasErrors(List<Finding> findings) {
        return findings.stream().anyMatch(finding -> finding.severity() == Severity.ERROR);
    }

    /** Compares in whole units of 0.1 mm, because that is what the machine will see. */
    private static void checkField(Bounds bounds, MachineProfile machine, List<Finding> findings) {
        long width = units(bounds.maxX()) - units(bounds.minX());
        long height = units(bounds.maxY()) - units(bounds.minY());
        long fieldWidth = units(machine.fieldWidthMm());
        long fieldHeight = units(machine.fieldHeightMm());
        if (width > fieldWidth || height > fieldHeight) {
            findings.add(new Finding(Severity.ERROR, "OUTSIDE_FIELD", text(
                    "The design is %.1f x %.1f mm, too big for the %.0f x %.0f mm field of the %s.",
                    width / 10.0, height / 10.0, machine.fieldWidthMm(), machine.fieldHeightMm(), machine.name())));
        } else if (2 * Math.max(-units(bounds.minX()), units(bounds.maxX())) > fieldWidth
                || 2 * Math.max(-units(bounds.minY()), units(bounds.maxY())) > fieldHeight) {
            findings.add(new Finding(Severity.ERROR, "OUTSIDE_FIELD",
                    "The design would fit, but it sits too far from the center of the hoop."));
        }
    }

    /** The frame moves during a jump too, so a jump out of the field is as wrong as a stitch. */
    private static boolean jumpsOutside(StitchPlan plan, MachineProfile machine) {
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                if (command instanceof Command.Jump(Point(double x, double y))
                        && (2 * Math.abs(units(x)) > units(machine.fieldWidthMm())
                        || 2 * Math.abs(units(y)) > units(machine.fieldHeightMm()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Measures from wherever the needle is, which after a jump is the place it jumped to. */
    private static int countLongStitches(StitchPlan plan) {
        int count = 0;
        Point needle = Point.ORIGIN;
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (units(needle.distanceTo(to)) > units(LONG_STITCH_MM)) {
                            count++;
                        }
                        needle = to;
                    }
                    case Command.Jump(Point to) -> needle = to;
                    case Command.Trim _ -> {
                    }
                }
            }
        }
        return count;
    }

    private static long units(double mm) {
        return Math.round(mm * 10);
    }

    private static String text(String format, Object... values) {
        return String.format(Locale.ROOT, format, values);
    }
}
