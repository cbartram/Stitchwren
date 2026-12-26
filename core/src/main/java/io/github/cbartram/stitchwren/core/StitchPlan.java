// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import java.util.List;
import java.util.Optional;

/**
 * A complete sewing plan. A thread change is the gap between two neighboring blocks.
 */
public record StitchPlan(List<StitchBlock> blocks) {
    public StitchPlan {
        blocks = List.copyOf(blocks);
    }

    /**
     * The area that gets sewn. Jumps don't count, and a plan without stitches has no bounds.
     */
    public Optional<Bounds> bounds() {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (StitchBlock block : blocks) {
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point(double x, double y))) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        return minX > maxX ? Optional.empty() : Optional.of(new Bounds(minX, minY, maxX, maxY));
    }

    public int stitchCount() {
        return blocks.stream().mapToInt(StitchBlock::stitchCount).sum();
    }

    public int threadChanges() {
        return Math.max(0, blocks.size() - 1);
    }
}
