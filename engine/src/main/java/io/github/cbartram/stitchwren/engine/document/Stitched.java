// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.List;

/**
 * A plan, and where its blocks come from.
 *
 * @param origins for each block of the plan, the source blocks that it is made of
 */
public record Stitched(StitchPlan plan, List<List<BlockRef>> origins) {
    public static final Stitched EMPTY = new Stitched(new StitchPlan(List.of()), List.of());

    public Stitched {
        origins = origins.stream().map(List::copyOf).toList();
        if (origins.size() != plan.blocks().size()) {
            throw new IllegalArgumentException("Every block needs its origins");
        }
    }
}
