// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

/**
 * One thing to draw on a page. All positions and lengths are points.
 */
public sealed interface PageItem {
    /** A straight line, centered on its two ends. */
    record Line(double x1, double y1, double x2, double y2, double width, int rgb, boolean dashed)
            implements PageItem {
    }

    /** A filled square with a black edge, the color of a thread. */
    record Swatch(double x, double y, double size, int rgb) implements PageItem {
    }

    /** A triangle that points up, with its tip at x and y. */
    record Arrow(double x, double y, double size) implements PageItem {
    }

    /**
     * One line of text.
     *
     * @param baseline where the letters stand
     * @param width    how wide the text is
     */
    record Text(double x, double baseline, double width, String text, double size, boolean bold)
            implements PageItem {
    }

    /**
     * The picture of the design.
     *
     * @param pointsPerPixel how large each of its pixels is on the page
     */
    record Design(double x, double y, int pixelWidth, int pixelHeight, double pointsPerPixel) implements PageItem {
    }
}
