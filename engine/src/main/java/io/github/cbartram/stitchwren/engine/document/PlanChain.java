// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Works out the stitches of a document. This is the one place that says which steps there are, and their order. The
 * result is what is shown, checked and written.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PlanChain {
    /**
     * Fixes are about the stitches of the objects, so they come before the order is changed, and the finishing has the
     * last word.
     */
    static final List<PlanStep> STEPS = steps(false);
    private static final List<PlanStep> OF_A_LAYOUT = steps(true);

    public static Stitched run(Document document) {
        return run(STEPS, document);
    }

    /**
     * The stitches of some designs of a layout of several, as they are sewn in it. Also a single design then gets the
     * locks at its ends that it has beside the others.
     */
    public static Stitched runPartOfLayout(Document part) {
        return run(OF_A_LAYOUT, part);
    }

    /**
     * The stitches without the locks and trims of the finishing, for who only asks about the order of sewing and the
     * thread changes. That takes much less time.
     */
    public static Stitched runWithoutFinishing(Document document) {
        return run(STEPS.subList(0, STEPS.size() - 1), document);
    }

    private static List<PlanStep> steps(boolean partOfLayout) {
        return List.of(new Generate(partOfLayout), new Correct(), new Optimize(), new Finish(partOfLayout));
    }

    private static Stitched run(List<PlanStep> steps, Document document) {
        Stitched result = Stitched.EMPTY;
        for (PlanStep step : steps) {
            result = step.apply(result, document);
        }
        return result;
    }
}
