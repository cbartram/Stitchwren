// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

/**
 * An axis aligned rectangle in millimeters.
 */
public record Bounds(double minX, double minY, double maxX, double maxY) {
    public Bounds {
        if (!(minX <= maxX && minY <= maxY)) {
            throw new IllegalArgumentException("Bounds are inside out");
        }
    }

    public double width() {
        return maxX - minX;
    }

    public double height() {
        return maxY - minY;
    }

    public Point center() {
        return new Point((minX + maxX) / 2, (minY + maxY) / 2);
    }
}
