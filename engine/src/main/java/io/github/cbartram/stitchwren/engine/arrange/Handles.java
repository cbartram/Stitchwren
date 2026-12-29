// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Where the handles of a design are, and what dragging one does. Positions are millimeters in the hoop.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Handles {
    /** The angles that turning snaps to. */
    public static final double TURN_STEP_DEGREES = 15;

    /**
     * Where a handle is.
     *
     * @param turnReachMm how far the turning handle stands from the top side, which depends on the zoom
     */
    public static Point at(Placed design, Handle handle, double turnReachMm) {
        double reach = handle == Handle.TURN ? Math.max(0, Limits.finite(turnReachMm, 0)) : 0;
        Bounds source = design.outline().source();
        Transform transform = design.transform();
        Point middle = place(design.outline(), transform, source.center());
        return offset(middle, transform, handle.across * source.width() * transform.scale() / 2,
                handle.down * (source.height() * transform.scale() / 2 + reach));
    }

    /**
     * The transform after a handle was dragged. Give the design as it was when the drag began, and where the mouse was
     * then and is now, so that nothing adds up over the steps of a drag.
     *
     * <p>A click, or a drag that ends where it began, gives the transform from the start. A design whose scale is
     * outside of the limits can be dragged towards them, and never jumps to them.
     *
     * <p>A corner or side handle scales the whole design, so that its shape stays. The opposite corner or side keeps
     * its place, or else the middle does. The scale stops at the limits, also when the mouse goes past the other side.
     * {@link Handle#TURN} turns the design around its middle.
     *
     * @param aroundMiddle whether the middle stays in place while scaling
     * @param snapTurn     whether the angle goes in steps of {@link #TURN_STEP_DEGREES}
     */
    public static Transform drag(Placed start, Handle handle, Point from, Point to, boolean aroundMiddle,
                                 boolean snapTurn) {
        if (from.equals(to)) {
            return start.transform();
        }
        return handle == Handle.TURN ? turn(start, from, to, snapTurn) : scale(start, handle, from, to, aroundMiddle);
    }

    private static Transform turn(Placed start, Point from, Point to, boolean snap) {
        Transform transform = start.transform();
        Point middle = place(start.outline(), transform, start.outline().center());
        if (from.equals(middle) || to.equals(middle)) {
            return transform;
        }
        double turned = Math.toDegrees(Math.atan2(to.y() - middle.y(), to.x() - middle.x())
                - Math.atan2(from.y() - middle.y(), from.x() - middle.x()));
        double degrees = Limits.finite(transform.degrees() + turned, transform.degrees());
        if (snap) {
            degrees = Math.rint(degrees / TURN_STEP_DEGREES) * TURN_STEP_DEGREES;
        }
        return transform.turnedTo(degrees);
    }

    private static Transform scale(Placed start, Handle handle, Point from, Point to, boolean aroundMiddle) {
        Transform transform = start.transform();
        Bounds source = start.outline().source();
        int across = aroundMiddle ? 0 : -handle.across;
        int down = aroundMiddle ? 0 : -handle.down;
        Point middle = place(start.outline(), transform, source.center());
        Point anchor = offset(middle, transform, across * source.width() * transform.scale() / 2,
                down * source.height() * transform.scale() / 2);
        Point grabbed = at(start, handle, 0);
        double armX = grabbed.x() - anchor.x();
        double armY = grabbed.y() - anchor.y();
        double length = armX * armX + armY * armY;
        if (!(length > 0)) {
            return transform;
        }
        double pulled = (armX + to.x() - from.x()) * armX + (armY + to.y() - from.y()) * armY;
        double wanted = Limits.finite(transform.scale() * (pulled / length), transform.scale());
        double next = Limits.millionths(Math.clamp(wanted,
                Math.min(StartingValues.SMALLEST_SCALE, transform.scale()),
                Math.max(StartingValues.LARGEST_SCALE, transform.scale())));
        if (next == transform.scale()) {
            return transform;
        }
        Transform scaled = transform.scaledTo(next);
        Point moved = offset(place(start.outline(), scaled, source.center()), scaled,
                across * source.width() * next / 2, down * source.height() * next / 2);
        return Limits.shifted(scaled, anchor.x() - moved.x(), anchor.y() - moved.y());
    }

    private static Point place(Outline outline, Transform transform, Point point) {
        return transform.apply(point, outline.center());
    }

    /** A point that lies this far right of and below another in the turned box. */
    private static Point offset(Point point, Transform transform, double right, double down) {
        double radians = Math.toRadians(transform.degrees());
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        return new Point(point.x() + cos * right - sin * down, point.y() + sin * right + cos * down);
    }
}
