// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.rules.LongStitches;
import io.github.cbartram.stitchwren.engine.rules.ShortStitches;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Applies every fix that is offered.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Fixes {
    /**
     * A fix comes before the ones whose findings it can change. Shrinking changes stitch lengths, merging short
     * stitches lowers the count that splitting adds to, and merging threads needs a plan without errors.
     */
    private static final List<String> ORDER =
            List.of("EMPTY_BLOCK", "OUTSIDE_FIELD", "SHORT_STITCH", "LONG_STITCH", "FORMAT_LIMIT");

    /**
     * A fix that was made.
     *
     * @param outcome what it did to this design, in plain words
     */
    public record Applied(Finding finding, String outcome) {
    }

    /**
     * @param plan    the plan with the fixes applied
     * @param applied what was fixed, in the order of the fixes
     */
    public record Result(StitchPlan plan, List<Applied> applied) {
        public Result {
            applied = List.copyOf(applied);
        }
    }

    /**
     * Applies each rule's fix at most once, so it always ends. Findings without a fix stay.
     *
     * @param check finds the problems of a plan
     */
    public static <E extends Exception> Result applyAll(StitchPlan plan, Check<E> check) throws E {
        StitchPlan result = plan;
        List<Applied> applied = new ArrayList<>();
        for (String code : ORDER) {
            for (Finding finding : check.findings(result)) {
                if (finding.code().equals(code) && finding.fix().isPresent()) {
                    StitchPlan before = result;
                    result = finding.fix().get().apply(before);
                    applied.add(new Applied(finding, outcome(code, before, result)));
                    break;
                }
            }
        }
        return new Result(result, applied);
    }

    /**
     * Says what a fix did, by comparing the plan before and after it.
     *
     * @param code the code of the finding that was fixed
     */
    public static String outcome(String code, StitchPlan before, StitchPlan after) {
        int blocks = before.blocks().size() - after.blocks().size();
        return switch (code) {
            case "EMPTY_BLOCK" -> "Removed " + counted(blocks, "thread color") + " that sewed nothing.";
            case "OUTSIDE_FIELD" -> moved(HoopFit.sewn(before).orElseThrow(), HoopFit.sewn(after).orElseThrow());
            case "SHORT_STITCH" -> "Merged " + counted(ShortStitches.count(before), "short stitch")
                    + ", which takes " + counted(before.stitchCount() - after.stitchCount(), "stitch") + " out.";
            case "LONG_STITCH" -> split(before, after);
            case "FORMAT_LIMIT" -> "Joined neighboring parts that use the same thread. "
                    + counted(before.blocks().size(), "part") + " became " + after.blocks().size() + ".";
            default -> throw new IllegalArgumentException("No fix for " + code);
        };
    }

    private static String moved(HoopFit.Area before, HoopFit.Area after) {
        double right = (after.minX() + after.maxX() - before.minX() - before.maxX()) / 20.0;
        double down = (after.minY() + after.maxY() - before.minY() - before.maxY()) / 20.0;
        List<String> ways = new ArrayList<>();
        if (right != 0) {
            ways.add(text("%.1f mm %s", Math.abs(right), right > 0 ? "right" : "left"));
        }
        if (down != 0) {
            ways.add(text("%.1f mm %s", Math.abs(down), down > 0 ? "down" : "up"));
        }
        String move = ways.isEmpty() ? "" : "Moved the design " + String.join(" and ", ways) + ".";
        if (before.width() == after.width() && before.height() == after.height()) {
            return move;
        }
        double kept = Math.max((double) after.width() / Math.max(1, before.width()),
                (double) after.height() / Math.max(1, before.height()));
        String shrunk = text("Shrunk the design by %.1f %%, to %.1f x %.1f mm. The smaller copy keeps every stitch, "
                + "so it is denser and stiffer.", (1 - kept) * 100, after.width() / 10.0, after.height() / 10.0);
        return move.isEmpty() ? shrunk : shrunk + " " + move;
    }

    /** A long stitch is either sewn in parts or, when it sews no line, turned into a jump. */
    private static String split(StitchPlan before, StitchPlan after) {
        long jumps = jumps(after) - jumps(before);
        long parted = LongStitches.count(before) - jumps;
        List<String> sentences = new ArrayList<>();
        if (parted > 0) {
            sentences.add("Split " + counted(parted, "long stitch") + ", which adds "
                    + counted(after.stitchCount() - before.stitchCount(), "stitch") + ".");
        }
        if (jumps > 0) {
            sentences.add("Turned " + counted(jumps, "long move") + " that sewed no line into "
                    + (jumps == 1 ? "a jump." : "jumps."));
        }
        return String.join(" ", sentences);
    }

    private static long jumps(StitchPlan plan) {
        return plan.blocks().stream().flatMap(block -> block.commands().stream())
                .filter(Command.Jump.class::isInstance).count();
    }

    private static String counted(long count, String noun) {
        String plural = noun.endsWith("ch") ? "es" : "s";
        return text("%,d %s%s", count, noun, count == 1 ? "" : plural);
    }

    private static String text(String format, Object... values) {
        return String.format(Locale.ROOT, format, values);
    }

    /** Finds the problems of a plan, and may fail while doing so. */
    @FunctionalInterface
    public interface Check<E extends Exception> {
        List<Finding> findings(StitchPlan plan) throws E;
    }
}
