// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Bounds;

/**
 * A rectangle of whole pixels to draw. All areas with the same scale share one grid, where pixel (0, 0) starts at the
 * hoop center. That is why neighboring areas fit together without a seam.
 *
 * @param pixelsPerMm the scale. With the pixels per millimeter of the screen, a design appears in its real size
 */
public record PixelArea(int left, int top, int width, int height, double pixelsPerMm) {
    /** Keeps the distance between any two positions within an int. */
    private static final int MAX_POSITION = 1_000_000_000;

    public PixelArea {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("A picture needs at least one pixel, got " + width + " x " + height);
        }
        if (!(pixelsPerMm > 0) || !Double.isFinite(pixelsPerMm)) {
            throw new IllegalArgumentException("Pixels per millimeter must be positive");
        }
    }

    /**
     * The smallest area that shows all of a part of the hoop.
     *
     * @throws IllegalArgumentException when it is too far from the hoop center for this scale
     */
    public static PixelArea covering(Bounds part, double pixelsPerMm) {
        int left = wholePixel(Math.floor(part.minX() * pixelsPerMm));
        int top = wholePixel(Math.floor(part.minY() * pixelsPerMm));
        int right = wholePixel(Math.ceil(part.maxX() * pixelsPerMm));
        int bottom = wholePixel(Math.ceil(part.maxY() * pixelsPerMm));
        return new PixelArea(left, top, Math.max(1, right - left), Math.max(1, bottom - top), pixelsPerMm);
    }

    /**
     * A picture of a fixed size, with the design in the middle and as large as it fits.
     *
     * @throws IllegalArgumentException when the design is too far from the hoop center to be drawn
     */
    public static PixelArea fitting(Bounds design, int width, int height) {
        double pixelsPerMm = Math.min(width / (design.width() + PlanRenderer.THREAD_WIDTH_MM),
                height / (design.height() + PlanRenderer.THREAD_WIDTH_MM));
        return new PixelArea(wholePixel(Math.rint(design.center().x() * pixelsPerMm - width / 2.0)),
                wholePixel(Math.rint(design.center().y() * pixelsPerMm - height / 2.0)), width, height, pixelsPerMm);
    }

    private static int wholePixel(double position) {
        if (Math.abs(position) > MAX_POSITION) {
            throw new IllegalArgumentException("Too far from the hoop center to be drawn");
        }
        return (int) position;
    }
}
