// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;
import java.util.List;

/**
 * An area in steps of 0.1 mm, as a machine file holds it.
 */
record Steps(long minX, long minY, long maxX, long maxY) {
    static Steps of(List<Point> points) {
        long minX = Long.MAX_VALUE;
        long minY = Long.MAX_VALUE;
        long maxX = Long.MIN_VALUE;
        long maxY = Long.MIN_VALUE;
        for (Point point : points) {
            long x = Math.round(point.x() * 10);
            long y = Math.round(point.y() * 10);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }
        return new Steps(minX, minY, maxX, maxY);
    }

    Steps union(Steps other) {
        return new Steps(Math.min(minX, other.minX), Math.min(minY, other.minY),
                Math.max(maxX, other.maxX), Math.max(maxY, other.maxY));
    }

    long min(Axis axis) {
        return axis == Axis.X ? minX : minY;
    }

    long max(Axis axis) {
        return axis == Axis.X ? maxX : maxY;
    }

    Steps shifted(Axis axis, long by) {
        return axis == Axis.X ? new Steps(minX + by, minY, maxX + by, maxY)
                : new Steps(minX, minY + by, maxX, maxY + by);
    }

    Bounds toBounds() {
        return new Bounds(minX / 10.0, minY / 10.0, maxX / 10.0, maxY / 10.0);
    }
}
