// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

/** The place for lock stitches and trims. It changes nothing yet. */
final class Finish implements PlanStep {
    @Override
    public Stitched apply(Stitched before, Document document) {
        return before;
    }
}
