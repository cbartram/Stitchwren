// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;

/** Which point of the area around a design a typed position means. */
public enum Reference {
    TOP_LEFT(0, 0),
    TOP(0.5, 0),
    TOP_RIGHT(1, 0),
    LEFT(0, 0.5),
    CENTER(0.5, 0.5),
    RIGHT(1, 0.5),
    BOTTOM_LEFT(0, 1),
    BOTTOM(0.5, 1),
    BOTTOM_RIGHT(1, 1);

    private final double across;
    private final double down;

    Reference(double across, double down) {
        this.across = across;
        this.down = down;
    }

    /** -1 when this point is on the low edge along an axis, 1 on the high edge, 0 in the middle. */
    int side(Axis axis) {
        return (int) Math.signum((axis == Axis.X ? across : down) - 0.5);
    }

    /** This point of an area. */
    public Point of(Bounds bounds) {
        return new Point(bounds.minX() + across * bounds.width(), bounds.minY() + down * bounds.height());
    }
}
