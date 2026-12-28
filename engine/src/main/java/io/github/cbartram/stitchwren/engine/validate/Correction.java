// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.rules.LongStitches;
import io.github.cbartram.stitchwren.engine.rules.ShortStitches;
import io.github.cbartram.stitchwren.engine.rules.ThreadBlocks;
import java.util.function.UnaryOperator;

/**
 * The change behind a {@link Fix} that a rule offers. It is data, so that a document that holds it can be compared and
 * written down.
 */
public sealed interface Correction extends UnaryOperator<StitchPlan> {
    record RemoveEmptyParts() implements Correction {
        @Override
        public StitchPlan apply(StitchPlan plan) {
            return ThreadBlocks.removeEmpty(plan);
        }
    }

    /**
     * Centers the design, or shrinks it a little, so that it is inside a sewing field of this size.
     *
     * @param shrinks whether it took shrinking when the fix was offered
     */
    record FitInField(double widthMm, double heightMm, boolean shrinks) implements Correction {
        @Override
        public StitchPlan apply(StitchPlan plan) {
            return HoopFit.fit(plan, widthMm, heightMm).map(HoopFit.Fitted::plan).orElse(plan);
        }
    }

    record MergeShortStitches() implements Correction {
        @Override
        public StitchPlan apply(StitchPlan plan) {
            return ShortStitches.merge(plan);
        }
    }

    record SplitLongStitches() implements Correction {
        @Override
        public StitchPlan apply(StitchPlan plan) {
            return LongStitches.split(plan);
        }
    }

    record JoinSameThread() implements Correction {
        @Override
        public StitchPlan apply(StitchPlan plan) {
            return ThreadBlocks.mergeNeighbors(plan);
        }
    }
}
