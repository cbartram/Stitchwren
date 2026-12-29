// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Placed;

/**
 * How a picture of a design has to move to show it under another transform: it is scaled and turned around a point,
 * which then goes to another one.
 *
 * @param scale   how much larger
 * @param degrees how far to turn, clockwise
 * @param from    the point of the picture, in millimeters in the hoop
 * @param to      where that point goes
 */
public record Motion(double scale, double degrees, Point from, Point to) {
    public static final Motion NONE = new Motion(1, 0, Point.ORIGIN, Point.ORIGIN);

    /** Both transforms keep the side that is mirrored, as dragging does. */
    static Motion between(Placed start, Transform next) {
        Transform before = start.transform();
        Point middle = Outlines.middle(start.outline());
        return new Motion(next.scale() / before.scale(), next.degrees() - before.degrees(),
                place(middle, before), place(middle, next));
    }

    public Point apply(Point point) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        double x = (point.x() - from.x()) * scale;
        double y = (point.y() - from.y()) * scale;
        return new Point(to.x() + cos * x - sin * y, to.y() + sin * x + cos * y);
    }

    /** Where the middle of a design is written, which is a whole step of 0.1 mm away from where it was as read. */
    private static Point place(Point middle, Transform transform) {
        return new Point(middle.x() + Math.rint(transform.x() * 10) / 10,
                middle.y() + Math.rint(transform.y() * 10) / 10);
    }
}
