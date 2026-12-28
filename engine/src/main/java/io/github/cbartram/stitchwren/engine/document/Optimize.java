// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

/** The place for sewing in an order with fewer thread changes. It changes nothing yet. */
final class Optimize implements PlanStep {
    @Override
    public Stitched apply(Stitched before, Document document) {
        return before;
    }
}
