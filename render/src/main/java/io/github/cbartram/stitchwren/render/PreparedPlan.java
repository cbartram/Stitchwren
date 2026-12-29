// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;

/**
 * The visible thread of a stitch plan, ready to be drawn any number of times. Make it once for each design. It never
 * changes, so several threads can draw from the same one at once.
 */
public final class PreparedPlan {
    /** How many pieces of thread share one rectangle, which lets the renderer skip what is out of sight. */
    static final int CHUNK = 128;

    private final int count;
    private final float[] coordinates;
    private final int[] rgb;
    private final boolean[] loose;
    /** The number of each piece's last stitch, counted from 1 over the whole plan. */
    private final int[] stitch;
    private final float[] chunkBounds;

    private PreparedPlan(int count, float[] coordinates, int[] rgb, boolean[] loose, int[] stitch) {
        this.count = count;
        this.coordinates = coordinates;
        this.rgb = rgb;
        this.loose = loose;
        this.stitch = stitch;
        this.chunkBounds = chunkBounds(count, coordinates);
    }

    /**
     * Finds the thread that stays visible. After a trim there is none until the next stitch. After a jump without a
     * trim, loose thread runs from the last stitch to the next one.
     */
    public static PreparedPlan of(StitchPlan plan) {
        int stitches = plan.stitchCount();
        float[] coordinates = new float[4 * stitches];
        int[] rgb = new int[stitches];
        boolean[] loose = new boolean[stitches];
        int[] stitch = new int[stitches];
        int sewn = 0;
        int count = 0;
        for (StitchBlock block : plan.blocks()) {
            Point needle = null;
            boolean jumped = false;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        sewn++;
                        if (needle != null) {
                            coordinates[4 * count] = (float) needle.x();
                            coordinates[4 * count + 1] = (float) needle.y();
                            coordinates[4 * count + 2] = (float) to.x();
                            coordinates[4 * count + 3] = (float) to.y();
                            rgb[count] = block.thread().rgb();
                            loose[count] = jumped;
                            stitch[count] = sewn;
                            count++;
                        }
                        needle = to;
                        jumped = false;
                    }
                    case Command.Jump _ -> jumped = true;
                    case Command.Trim _ -> needle = null;
                }
            }
        }
        return new PreparedPlan(count, coordinates, rgb, loose, stitch);
    }

    private static float[] chunkBounds(int count, float[] coordinates) {
        float[] bounds = new float[4 * Math.ceilDiv(count, CHUNK)];
        for (int chunk = 0; 4 * chunk < bounds.length; chunk++) {
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 4 * chunk * CHUNK; i < 4 * Math.min(count, (chunk + 1) * CHUNK); i += 2) {
                minX = Math.min(minX, coordinates[i]);
                minY = Math.min(minY, coordinates[i + 1]);
                maxX = Math.max(maxX, coordinates[i]);
                maxY = Math.max(maxY, coordinates[i + 1]);
            }
            bounds[4 * chunk] = minX;
            bounds[4 * chunk + 1] = minY;
            bounds[4 * chunk + 2] = maxX;
            bounds[4 * chunk + 3] = maxY;
        }
        return bounds;
    }

    /** How many pieces there are in the whole plan: lines from one stitch to the next, loose or not. */
    public int count() {
        return count;
    }

    /** How many pieces are there once the first stitches of the plan are sewn. */
    public int piecesWithin(int stitches) {
        int low = 0;
        int high = count;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (stitch[middle] <= stitches) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    float fromX(int piece) {
        return coordinates[4 * piece];
    }

    float fromY(int piece) {
        return coordinates[4 * piece + 1];
    }

    float toX(int piece) {
        return coordinates[4 * piece + 2];
    }

    float toY(int piece) {
        return coordinates[4 * piece + 3];
    }

    int rgb(int piece) {
        return rgb[piece];
    }

    /** Whether the piece lies loose on the fabric, because the machine jumped there without cutting it. */
    boolean loose(int piece) {
        return loose[piece];
    }

    /** Whether the piece is sewn on from where the one before it ended, with the same thread. */
    boolean continues(int piece) {
        return piece > 0 && !loose[piece] && !loose[piece - 1] && rgb[piece] == rgb[piece - 1]
                && fromX(piece) == toX(piece - 1) && fromY(piece) == toY(piece - 1);
    }

    int chunks() {
        return chunkBounds.length / 4;
    }

    int chunkEnd(int chunk) {
        return Math.min(count, (chunk + 1) * CHUNK);
    }

    boolean chunkTouches(int chunk, double minX, double minY, double maxX, double maxY) {
        return chunkBounds[4 * chunk] <= maxX && chunkBounds[4 * chunk + 2] >= minX
                && chunkBounds[4 * chunk + 1] <= maxY && chunkBounds[4 * chunk + 3] >= minY;
    }
}
