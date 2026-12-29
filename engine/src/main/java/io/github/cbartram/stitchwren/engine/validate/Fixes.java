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

    /** More rounds through {@link #ORDER} than any plan can take, see {@link #applyAll}. */
    private static final int MOST_ROUNDS = 8;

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
     * Applies the offered fixes in rounds, until a round finds none. Findings without a fix stay. A fix can open the way
     * for an earlier one: merging short stitches can take away a jump, so that the plan can be moved into the field, and
     * turning a long move into a jump can join two lines, which then have short stitches to merge.
     *
     * <p>This ends. Nothing brings back an empty part, takes a plan out of the field or puts joinable parts side by side
     * again, so removing, fitting and joining happen once at most, and a design is never shrunk twice. Only fitting can
     * make a stitch long again, so splitting happens twice at most. Merging always takes stitches out and needs one of
     * the others to have something to do again.
     *
     * @param check finds the problems of a plan
     */
    public static <E extends Exception> Result applyAll(StitchPlan plan, Check<E> check) throws E {
        StitchPlan result = plan;
        List<Applied> applied = new ArrayList<>();
        List<Finding> findings = check.findings(result);
        boolean changed = true;
        for (int round = 0; changed && round < MOST_ROUNDS; round++) {
            changed = false;
            for (String code : ORDER) {
                for (Finding finding : findings) {
                    if (finding.code().equals(code) && finding.fix().isPresent()) {
                        StitchPlan before = result;
                        result = finding.fix().get().apply(before);
                        applied.add(new Applied(finding, outcome(code, before, result)));
                        findings = check.findings(result);
                        changed = true;
                        break;
                    }
                }
            }
        }
        return new Result(result, applied);
    }

    /**
     * Says what a fix did, by comparing the plan before and after it, with lengths in millimeters.
     *
     * @param code the code of the finding that was fixed
     */
    public static String outcome(String code, StitchPlan before, StitchPlan after) {
        return describe(code, before, after, LengthText.MILLIMETERS, false, false);
    }

    /** Says what a fix is going to do, for showing it before it is applied. */
    public static String preview(String code, StitchPlan before, StitchPlan after, LengthText lengths) {
        return describe(code, before, after, lengths, true, false);
    }

    /**
     * The same for a plan of one or of several designs.
     *
     * @param several whether it is a layout of more than one design, which the words then are about
     */
    public static String preview(String code, StitchPlan before, StitchPlan after, LengthText lengths,
                                 boolean several) {
        return describe(code, before, after, lengths, true, several);
    }

    private static String describe(String code, StitchPlan before, StitchPlan after, LengthText lengths,
                                   boolean ahead, boolean several) {
        int blocks = before.blocks().size() - after.blocks().size();
        return switch (code) {
            case "EMPTY_BLOCK" -> (ahead ? "This will remove " : "Removed ") + counted(blocks, "part")
                    + " that sewed nothing.";
            case "OUTSIDE_FIELD" -> moved(HoopFit.sewn(before).orElseThrow(), HoopFit.sewn(after).orElseThrow(),
                    lengths, ahead, several);
            case "SHORT_STITCH" -> (ahead ? "This will merge " : "Merged ")
                    + counted(ShortStitches.count(before), "short stitch") + (ahead ? ", which will take "
                    : ", which takes ")
                    + counted(before.stitchCount() - after.stitchCount(), "stitch") + " out.";
            case "LONG_STITCH" -> split(before, after, ahead);
            case "FORMAT_LIMIT" -> (ahead ? "This will join " : "Joined ")
                    + "neighboring parts that use the same thread. " + counted(before.blocks().size(), "part")
                    + (ahead ? " will become " : " became ") + after.blocks().size() + ".";
            default -> throw new IllegalArgumentException("No fix for " + code);
        };
    }

    private static String moved(HoopFit.Area before, HoopFit.Area after, LengthText lengths, boolean ahead,
                                boolean several) {
        double right = (after.minX() + after.maxX() - before.minX() - before.maxX()) / 20.0;
        double down = (after.minY() + after.maxY() - before.minY() - before.maxY()) / 20.0;
        List<String> ways = new ArrayList<>();
        if (right != 0) {
            ways.add(lengths.stitch(Math.abs(right)) + (right > 0 ? " right" : " left"));
        }
        if (down != 0) {
            ways.add(lengths.stitch(Math.abs(down)) + (down > 0 ? " down" : " up"));
        }
        String move = ways.isEmpty() ? ""
                : (ahead ? "This will move " : "Moved ") + (several ? "all designs " : "the design ")
                        + String.join(" and ", ways) + ".";
        if (before.width() == after.width() && before.height() == after.height()) {
            return move;
        }
        double kept = Math.max((double) after.width() / Math.max(1, before.width()),
                (double) after.height() / Math.max(1, before.height()));
        String size = lengths.size(after.width() / 10.0, after.height() / 10.0);
        String shrunk;
        if (several) {
            shrunk = text(ahead
                            ? "This will shrink every design by %.1f %%, so that the layout is %s. Each smaller copy "
                                    + "will keep every stitch, so it will be denser and stiffer."
                            : "Shrunk every design by %.1f %%, so that the layout is %s. Each smaller copy keeps "
                                    + "every stitch, so it is denser and stiffer.",
                    (1 - kept) * 100, size);
        } else {
            shrunk = text(ahead
                            ? "This will shrink the design by %.1f %%, to %s. The smaller copy will keep every "
                                    + "stitch, so it will be denser and stiffer."
                            : "Shrunk the design by %.1f %%, to %s. The smaller copy keeps every stitch, "
                                    + "so it is denser and stiffer.",
                    (1 - kept) * 100, size);
        }
        return move.isEmpty() ? shrunk : shrunk + " " + move;
    }

    /** A long stitch is either sewn in parts or, when it sews no line, turned into a jump. */
    private static String split(StitchPlan before, StitchPlan after, boolean ahead) {
        long jumps = jumps(after) - jumps(before);
        long parted = LongStitches.count(before) - jumps;
        List<String> sentences = new ArrayList<>();
        if (parted > 0) {
            sentences.add((ahead ? "This will split " : "Split ") + counted(parted, "long stitch")
                    + (ahead ? ", which will add " : ", which adds ")
                    + counted(after.stitchCount() - before.stitchCount(), "stitch") + ".");
        }
        if (jumps > 0) {
            sentences.add((ahead ? "This will turn " : "Turned ") + counted(jumps, "long move")
                    + " that sewed no line into " + (jumps == 1 ? "a jump." : "jumps."));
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
