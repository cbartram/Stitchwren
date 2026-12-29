// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Bounds;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Draws any part of a design at any size. It needs no display, and several threads can draw at the same time.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PlanRenderer {
    public static final double THREAD_WIDTH_MM = 0.4;
    /**
     * How wide a thread has to be in the picture to get light and shade. Below this, the lit middle and the dark edges
     * of a thread share the same pixels, so threads are flat lines.
     */
    public static final double SHADED_FROM_PX = 2.5;
    /** How wide a line is when flat threads are asked for. Thinner than a thread, so that neighbors stay apart. */
    private static final double FLAT_WIDTH_MM = THREAD_WIDTH_MM / 2;

    private static final int FIELD_COLOR = 0x9A9A9A;
    private static final int JUMP_COLOR = 0x808080;
    private static final double LOOSE_WIDTH_MM = THREAD_WIDTH_MM / 3;
    private static final double DASH_MM = 1;
    private static final double CENTER_MARK_MM = 2;
    private static final int BLOCK = 512;
    private static final int MAX_SAMPLES = 16;

    /**
     * Returns a picture without transparency. All its pixels have the alpha value 255, so their int values also work
     * as ARGB without a conversion.
     */
    public static BufferedImage render(PreparedPlan plan, PixelArea area, RenderOptions options) {
        return render(plan, area, options, shades(options, area.pixelsPerMm()));
    }

    static boolean shades(RenderOptions options, double pixelsPerMm) {
        return !options.flat() && THREAD_WIDTH_MM * pixelsPerMm >= SHADED_FROM_PX;
    }

    static BufferedImage render(PreparedPlan plan, PixelArea area, RenderOptions options, boolean shaded) {
        BufferedImage image = new BufferedImage(area.width(), area.height(), BufferedImage.TYPE_INT_RGB);
        int[] picture = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        int samples = samples(area.pixelsPerMm());
        int step = BLOCK / samples;
        for (int y = 0; y < area.height(); y += step) {
            for (int x = 0; x < area.width(); x += step) {
                int width = Math.min(step, area.width() - x) * samples;
                int height = Math.min(step, area.height() - y) * samples;
                double left = ((double) area.left() + x) * samples;
                double top = ((double) area.top() + y) * samples;
                StrokeRaster raster = new StrokeRaster(left, top, width, height);
                drawThread(raster, plan, new Bounds(left, top, left + width, top + height),
                        area.pixelsPerMm() * samples, options, shaded);
                options.field().ifPresent(field -> drawField(raster, field, area.pixelsPerMm(), samples));
                raster.copyTo(picture, y * area.width() + x, area.width(), samples, options.background());
            }
        }
        return image;
    }

    /** Thin threads are drawn larger and then made smaller, so that their width stays true. */
    static int samples(double pixelsPerMm) {
        int samples = 1;
        while (samples < MAX_SAMPLES && THREAD_WIDTH_MM * pixelsPerMm * samples < 2) {
            samples *= 2;
        }
        return samples;
    }

    /** Draws the outline of the field and a small cross at the hoop center, one pixel wide. */
    static void drawField(StrokeRaster raster, Bounds field, double pixelsPerMm, int samples) {
        double left = middleOfPixel(field.minX() * pixelsPerMm) * samples;
        double top = middleOfPixel(field.minY() * pixelsPerMm) * samples;
        double right = middleOfPixel(field.maxX() * pixelsPerMm) * samples;
        double bottom = middleOfPixel(field.maxY() * pixelsPerMm) * samples;
        double center = middleOfPixel(0) * samples;
        double mark = CENTER_MARK_MM * pixelsPerMm * samples;
        double radius = samples / 2.0;
        raster.flat(left, top, right, top, radius, FIELD_COLOR);
        raster.flat(right, top, right, bottom, radius, FIELD_COLOR);
        raster.flat(right, bottom, left, bottom, radius, FIELD_COLOR);
        raster.flat(left, bottom, left, top, radius, FIELD_COLOR);
        raster.flat(center - mark, center, center + mark, center, radius, FIELD_COLOR);
        raster.flat(center, center - mark, center, center + mark, radius, FIELD_COLOR);
    }

    private static double middleOfPixel(double position) {
        return Math.floor(position) + 0.5;
    }

    /** Draws from the last stitch to the first, because the raster wants the top one first. */
    private static void drawThread(StrokeRaster raster, PreparedPlan plan, Bounds block, double scale,
                                   RenderOptions options, boolean shaded) {
        double reach = reach(scale);
        double minX = (block.minX() - reach) / scale;
        double minY = (block.minY() - reach) / scale;
        double maxX = (block.maxX() + reach) / scale;
        double maxY = (block.maxY() + reach) / scale;
        for (int chunk = plan.chunks() - 1; chunk >= 0; chunk--) {
            if (!plan.chunkTouches(chunk, minX, minY, maxX, maxY)) {
                continue;
            }
            for (int i = plan.chunkEnd(chunk) - 1; i >= chunk * PreparedPlan.CHUNK; i--) {
                drawPiece(raster, plan, i, plan.count(), scale, options, shaded);
            }
        }
    }

    /** How far from its line a piece can color a pixel, in pixels of the raster. */
    static double reach(double scale) {
        return THREAD_WIDTH_MM / 2 * scale + 1;
    }

    /**
     * Draws one piece below everything that is there.
     *
     * @param pieces how many pieces of the plan are in the picture, which says whether another one goes on from this
     * @param scale  pixels of the raster per millimeter
     */
    static void drawPiece(StrokeRaster raster, PreparedPlan plan, int i, int pieces, double scale,
                          RenderOptions options, boolean shaded) {
        double radius = (options.flat() ? FLAT_WIDTH_MM : THREAD_WIDTH_MM) / 2 * scale;
        double fromX = plan.fromX(i) * scale;
        double fromY = plan.fromY(i) * scale;
        double toX = plan.toX(i) * scale;
        double toY = plan.toY(i) * scale;
        if (plan.loose(i)) {
            if (options.showJumps()) {
                raster.dashed(fromX, fromY, toX, toY, LOOSE_WIDTH_MM / 2 * scale, JUMP_COLOR, DASH_MM * scale);
            }
        } else if (shaded) {
            raster.thread(fromX, fromY, toX, toY, radius, plan.rgb(i));
        } else {
            boolean goesOn = i + 1 < pieces && plan.continues(i + 1);
            raster.flatPiece(fromX, fromY, toX, toY, radius, plan.rgb(i), plan.continues(i),
                    goesOn ? plan.toX(i + 1) * scale : toX, goesOn ? plan.toY(i + 1) * scale : toY);
        }
    }
}
