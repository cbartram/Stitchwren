// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;

/**
 * The visible thread of a plan as line segments in flat arrays, in sewing order. Bounds for every run of
 * {@link #CHUNK} segments let a painter skip what is out of sight.
 */
final class Segments {
    static final int CHUNK = 128;

    final int count;
    final float[] coordinates;
    final int[] rgb;
    private final float[] chunkBounds;

    private Segments(int count, float[] coordinates, int[] rgb) {
        this.count = count;
        this.coordinates = coordinates;
        this.rgb = rgb;
        this.chunkBounds = new float[4 * chunks()];
        for (int chunk = 0; chunk < chunks(); chunk++) {
            float minX = Float.MAX_VALUE;
            float minY = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float maxY = -Float.MAX_VALUE;
            for (int i = 4 * chunk * CHUNK; i < 4 * chunkEnd(chunk); i += 2) {
                minX = Math.min(minX, coordinates[i]);
                maxX = Math.max(maxX, coordinates[i]);
                minY = Math.min(minY, coordinates[i + 1]);
                maxY = Math.max(maxY, coordinates[i + 1]);
            }
            chunkBounds[4 * chunk] = minX;
            chunkBounds[4 * chunk + 1] = minY;
            chunkBounds[4 * chunk + 2] = maxX;
            chunkBounds[4 * chunk + 3] = maxY;
        }
    }

    static Segments of(StitchPlan plan) {
        float[] coordinates = new float[4 * plan.stitchCount()];
        int[] rgb = new int[plan.stitchCount()];
        int count = 0;
        for (StitchBlock block : plan.blocks()) {
            Point needle = null;
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    if (needle != null) {
                        coordinates[4 * count] = (float) needle.x();
                        coordinates[4 * count + 1] = (float) needle.y();
                        coordinates[4 * count + 2] = (float) to.x();
                        coordinates[4 * count + 3] = (float) to.y();
                        rgb[count++] = block.thread().rgb();
                    }
                    needle = to;
                } else {
                    needle = null;
                }
            }
        }
        return new Segments(count, coordinates, rgb);
    }

    int chunks() {
        return Math.ceilDiv(count, CHUNK);
    }

    int chunkEnd(int chunk) {
        return Math.min(count, (chunk + 1) * CHUNK);
    }

    boolean chunkTouches(int chunk, double minX, double minY, double maxX, double maxY) {
        return chunkBounds[4 * chunk] <= maxX && chunkBounds[4 * chunk + 2] >= minX
                && chunkBounds[4 * chunk + 1] <= maxY && chunkBounds[4 * chunk + 3] >= minY;
    }
}
