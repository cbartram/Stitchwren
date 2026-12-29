// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;

/** Finds the place of a design that is added. */
@FunctionalInterface
public interface Placement {
    /** Where the file of the design puts it. */
    Placement AS_IN_FILE = (_, _) -> Transform.IDENTITY;

    /**
     * @param before the document that the design is added to, with the designs that were added just before it
     * @param design the stitches of the new design as they were read
     */
    Transform place(Document before, StitchPlan design);
}
