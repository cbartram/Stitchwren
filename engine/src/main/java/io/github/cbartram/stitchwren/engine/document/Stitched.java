// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.List;

/**
 * A plan, and where its blocks come from.
 *
 * @param origins   for each block of the plan, the source blocks that it is made of
 * @param traces    for each block, one entry for each of its stitches. Empty when the finishing has nothing to do with
 *                  this document
 * @param finishing what the finishing added to the plan
 * @param reordered whether the order of sewing is another one than without "Fewer thread changes"
 */
public record Stitched(StitchPlan plan, List<List<BlockRef>> origins, List<List<Trace>> traces,
                       Finishing finishing, boolean reordered) {
    public static final Stitched EMPTY = new Stitched(new StitchPlan(List.of()), List.of());

    public Stitched {
        origins = origins.stream().map(List::copyOf).toList();
        traces = traces.stream().map(List::copyOf).toList();
        if (origins.size() != plan.blocks().size() || !traces.isEmpty() && traces.size() != origins.size()) {
            throw new IllegalArgumentException("Every block needs its origins");
        }
    }

    /** A plan in the order that its objects and fixes give. */
    public Stitched(StitchPlan plan, List<List<BlockRef>> origins, List<List<Trace>> traces, Finishing finishing) {
        this(plan, origins, traces, finishing, false);
    }

    /** A plan that the finishing hasn't touched and won't. */
    public Stitched(StitchPlan plan, List<List<BlockRef>> origins) {
        this(plan, origins, List.of(), Finishing.NONE);
    }
}
