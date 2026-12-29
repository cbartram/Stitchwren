// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A small block of the picture that can be drawn as it looks after any number of pieces of the plan, fast enough to
 * follow a hand or a running machine.
 *
 * <p>The block lists the pieces that touch it, and keeps the picture of the first 256, 512 and so on of them, without
 * the background. A picture then draws at most 256 pieces on top of one that is kept, wherever in the plan it stops.
 * With all pieces it is drawn like {@link PlanRenderer} draws it, pixel by pixel the same. In between, a pixel at the
 * edge of two threads can differ a little from a plan that ends there.
 *
 * <p>A block is for one thread at a time. Different blocks can be drawn at the same time.
 */
public final class SewnBlock {
    /** How many pieces of the block lie between two kept pictures. */
    static final int KEPT_EVERY = 256;

    private final PreparedPlan plan;
    private final RenderOptions options;
    private final PixelArea area;
    private final boolean shaded;
    private final int samples;
    private final double scale;
    /** The pieces of the plan that can color a pixel of the block, in sewing order. */
    private final int[] touching;
    /** The picture of the first {@code (i + 1) * KEPT_EVERY} of them. */
    private final List<int[]> kept = new ArrayList<>();

    public SewnBlock(PreparedPlan plan, PixelArea area, RenderOptions options) {
        this.plan = plan;
        this.area = area;
        this.options = options;
        this.shaded = PlanRenderer.shades(options, area.pixelsPerMm());
        this.samples = PlanRenderer.samples(area.pixelsPerMm());
        this.scale = area.pixelsPerMm() * samples;
        this.touching = touching();
    }

    /** How wide a block should be, in pixels of the picture, so that its raster stays small. */
    public static int sizeFor(double pixelsPerMm) {
        return Math.max(64, 128 / PlanRenderer.samples(pixelsPerMm));
    }

    private int[] touching() {
        double left = (double) area.left() * samples;
        double top = (double) area.top() * samples;
        double reach = PlanRenderer.reach(scale);
        double minX = (left - reach) / scale;
        double minY = (top - reach) / scale;
        double maxX = (left + area.width() * samples + reach) / scale;
        double maxY = (top + area.height() * samples + reach) / scale;
        int[] found = new int[64];
        int count = 0;
        for (int chunk = 0; chunk < plan.chunks(); chunk++) {
            if (!plan.chunkTouches(chunk, minX, minY, maxX, maxY)) {
                continue;
            }
            for (int i = chunk * PreparedPlan.CHUNK; i < plan.chunkEnd(chunk); i++) {
                if (Math.max(plan.fromX(i), plan.toX(i)) < minX || Math.min(plan.fromX(i), plan.toX(i)) > maxX
                        || Math.max(plan.fromY(i), plan.toY(i)) < minY || Math.min(plan.fromY(i), plan.toY(i)) > maxY
                        || plan.loose(i) && !options.showJumps()) {
                    continue;
                }
                if (count == found.length) {
                    found = Arrays.copyOf(found, 2 * count);
                }
                found[count++] = i;
            }
        }
        return Arrays.copyOf(found, count);
    }

    /**
     * How many of the pieces that touch this block are among the first pieces of the plan. The picture is the same for
     * two numbers of pieces that give the same answer here.
     */
    public int touchedBy(int pieces) {
        int found = Arrays.binarySearch(touching, pieces);
        return found >= 0 ? found : -found - 1;
    }

    /** How much memory the kept pictures take. */
    public long keptBytes() {
        return (long) kept.size() * 4 * area.width() * samples * area.height() * samples;
    }

    /**
     * Draws the block as it looks after the first pieces of the plan, with the alpha value 255 everywhere.
     *
     * @param target of the size of the area, row by row
     * @param keep   whether pictures that are made on the way may be kept
     */
    public void draw(int pieces, int[] target, boolean keep) {
        StrokeRaster raster = raster();
        int end = touchedBy(pieces);
        int from = 0;
        int[] under = null;
        if (pieces < plan.count()) {
            int wanted = end / KEPT_EVERY;
            while (keep && kept.size() < wanted) {
                StrokeRaster next = raster();
                int start = kept.size() * KEPT_EVERY;
                stack(next, start, start + KEPT_EVERY, plan.count());
                if (!kept.isEmpty()) {
                    next.below(kept.getLast());
                }
                kept.add(next.pixels());
            }
            int use = Math.min(wanted, kept.size());
            if (use > 0) {
                from = use * KEPT_EVERY;
                under = kept.get(use - 1);
            }
        }
        stack(raster, from, end, pieces);
        if (under != null) {
            raster.below(under);
        }
        options.field().ifPresent(field -> PlanRenderer.drawField(raster, field, area.pixelsPerMm(), samples));
        raster.copyTo(target, 0, area.width(), samples, options.background());
    }

    private StrokeRaster raster() {
        return new StrokeRaster((double) area.left() * samples, (double) area.top() * samples,
                area.width() * samples, area.height() * samples);
    }

    /** Draws some of the touching pieces, the last one first. */
    private void stack(StrokeRaster raster, int from, int to, int pieces) {
        for (int i = to - 1; i >= from; i--) {
            PlanRenderer.drawPiece(raster, plan, touching[i], pieces, scale, options, shaded);
        }
    }
}
