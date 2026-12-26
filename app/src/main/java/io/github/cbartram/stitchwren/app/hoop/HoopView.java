// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;

/**
 * Which part of the hoop is on screen. Positions on screen are in logical pixels from the middle of the canvas.
 *
 * @param centerX the position at the middle of the canvas, in millimeters
 * @param scale   logical pixels per millimeter
 */
public record HoopView(double centerX, double centerY, double scale) {
    /** The smallest scale, unless the whole design needs an even smaller one to fit. */
    public static final double MIN_SCALE = 1;
    public static final double MAX_SCALE = 200;
    /** The room around the whole hoop, as a share of its size on each side. */
    private static final double MARGIN = 0.06;
    private static final double MM_PER_INCH = 25.4;
    /** A screen that reports a density outside this range has it wrong. */
    private static final double MIN_DPI = 50;
    private static final double MAX_DPI = 600;
    private static final double USUAL_DPI = 96;

    /** A view that shows all of a part of the hoop in a canvas of this size. */
    public static HoopView fit(double width, double height, Bounds shown) {
        double room = 1 + 2 * MARGIN;
        double scale = Math.min(width / (shown.width() * room), height / (shown.height() * room));
        Point center = shown.center();
        return new HoopView(center.x(), center.y(),
                scale > 0 && Double.isFinite(scale) ? Math.min(scale, MAX_SCALE) : MIN_SCALE);
    }

    /**
     * The scale at which a millimeter of the design is a millimeter on the screen.
     *
     * @param dpi how many logical pixels of the screen make an inch
     */
    public static double realSizeScale(double dpi) {
        return (dpi >= MIN_DPI && dpi <= MAX_DPI ? dpi : USUAL_DPI) / MM_PER_INCH;
    }

    /** The position in millimeters that is at a place on the screen. */
    public Point at(double x, double y) {
        return new Point(centerX + x / scale, centerY + y / scale);
    }

    /**
     * Zooms while the position under the cursor or the fingers stays where it is. A factor that isn't a positive
     * number changes nothing, because a Mac can report zero, negative and infinite ones.
     *
     * @param minScale how far out the view may go
     */
    public HoopView zoom(double factor, double x, double y, double minScale) {
        if (!(factor > 0) || !Double.isFinite(factor) || !Double.isFinite(x) || !Double.isFinite(y)) {
            return this;
        }
        // A view that is already beyond a limit stays where it is instead of jumping back.
        double next = Math.clamp(scale * factor, Math.min(minScale, scale), Math.max(MAX_SCALE, scale));
        return new HoopView(centerX + x / scale - x / next, centerY + y / scale - y / next, next);
    }

    /**
     * Moves the picture by a distance on the screen. The middle of the canvas doesn't leave the given area, so the
     * design can't get lost.
     */
    public HoopView pan(double dx, double dy, Bounds within) {
        if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
            return this;
        }
        // Zooming can leave the middle outside the area. It then only must not go further out.
        double x = Math.clamp(centerX - dx / scale, Math.min(within.minX(), centerX),
                Math.max(within.maxX(), centerX));
        double y = Math.clamp(centerY - dy / scale, Math.min(within.minY(), centerY),
                Math.max(within.maxY(), centerY));
        return new HoopView(x, y, scale);
    }
}
