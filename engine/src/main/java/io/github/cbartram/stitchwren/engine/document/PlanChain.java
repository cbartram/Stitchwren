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
    static final List<PlanStep> STEPS = List.of(new Generate(), new Correct(), new Optimize(), new Finish());

    public static Stitched run(Document document) {
        Stitched result = Stitched.EMPTY;
        for (PlanStep step : STEPS) {
            result = step.apply(result, document);
        }
        return result;
    }
}
