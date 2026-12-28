// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.Objects;

/**
 * A way out of a finding. Applying it gives a new plan and leaves the old one as it is.
 *
 * @param label  a short name for a button, in plain words
 * @param change what it does to a plan
 */
public record Fix(String label, Correction change) {
    public Fix {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(change, "change");
    }

    /** The fix for this correction, with its name. */
    public static Fix of(Correction change) {
        return new Fix(label(change), change);
    }

    /** What a person is told that a correction does. */
    public static String label(Correction change) {
        return switch (change) {
            case Correction.RemoveEmptyParts _ -> "Remove the empty parts";
            case Correction.FitInField fit -> fit.shrinks() ? "Shrink it to fit" : "Center it";
            case Correction.MergeShortStitches _ -> "Merge the short stitches";
            case Correction.SplitLongStitches _ -> "Split the long stitches";
            case Correction.JoinSameThread _ -> "Join parts with the same thread";
        };
    }

    public StitchPlan apply(StitchPlan plan) {
        return change.apply(plan);
    }
}
