// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

/** One step from a document to its stitches. A step is a pure function. */
@FunctionalInterface
public interface PlanStep {
    /**
     * @param before   what the steps before made
     * @param document what it was made from
     */
    Stitched apply(Stitched before, Document document);
}
