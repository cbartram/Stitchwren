// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

/**
 * A position in millimeters. X points right, Y points down, and the origin is the hoop center.
 */
public record Point(double x, double y) {
    public static final Point ORIGIN = new Point(0, 0);

    public Point {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("A position must be finite, got " + x + ", " + y);
        }
    }

    public double distanceTo(Point other) {
        return Math.hypot(other.x - x, other.y - y);
    }
}
