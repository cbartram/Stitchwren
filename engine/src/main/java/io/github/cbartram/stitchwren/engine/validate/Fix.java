// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * A way out of a finding. Applying it gives a new plan and leaves the old one as it is.
 *
 * @param label  a short name for a button, in plain words
 * @param change a pure function from plan to plan
 */
public record Fix(String label, UnaryOperator<StitchPlan> change) {
    public Fix {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(change, "change");
    }

    public StitchPlan apply(StitchPlan plan) {
        return change.apply(plan);
    }
}
