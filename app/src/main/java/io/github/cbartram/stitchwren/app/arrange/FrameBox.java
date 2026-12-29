// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.engine.arrange.Handle;
import io.github.cbartram.stitchwren.engine.arrange.Handles;
import io.github.cbartram.stitchwren.engine.arrange.Placed;
import java.util.List;
import java.util.Optional;

/**
 * The frame of a picked design as it is on screen: the box around it, which turns with it, and its handles. The frame
 * of a small design is drawn larger than the design, so that there is room to take hold of it between the handles.
 * Positions are millimeters in the hoop.
 *
 * @param middle     of the box
 * @param halfWidth  half of the width of the frame
 * @param halfHeight half of the height of the frame
 * @param realWidth  half of the width of the design
 * @param realHeight half of the height of the design
 * @param degrees    how far the box is turned, clockwise
 * @param pixel      how long one pixel of the screen is
 */
public record FrameBox(Point middle, double halfWidth, double halfHeight, double realWidth, double realHeight,
                       double degrees, double pixel) {
    /** Half of the smallest width and height of a frame on screen. */
    static final double SMALLEST_HALF_PIXELS = 24;
    /** How far the turning handle stands above the frame on screen. */
    static final double TURN_PIXELS = 26;
    /** How far from the middle of a handle still takes hold of it. */
    static final double HANDLE_REACH_PIXELS = 9;
    /** Corners come before sides, and the turning handle before both. */
    private static final List<Handle> ORDER = List.of(Handle.TURN, Handle.TOP_LEFT, Handle.TOP_RIGHT,
            Handle.BOTTOM_RIGHT, Handle.BOTTOM_LEFT, Handle.TOP, Handle.RIGHT, Handle.BOTTOM, Handle.LEFT);

    /** @param scale pixels of the screen for a millimeter */
    public static FrameBox of(Placed design, double scale) {
        Point left = Handles.at(design, Handle.LEFT, 0);
        Point right = Handles.at(design, Handle.RIGHT, 0);
        Point top = Handles.at(design, Handle.TOP, 0);
        Point bottom = Handles.at(design, Handle.BOTTOM, 0);
        double width = Math.hypot(right.x() - left.x(), right.y() - left.y()) / 2;
        double height = Math.hypot(bottom.x() - top.x(), bottom.y() - top.y()) / 2;
        double least = SMALLEST_HALF_PIXELS / scale;
        return new FrameBox(new Point((left.x() + right.x()) / 2, (left.y() + right.y()) / 2),
                Math.max(width, least), Math.max(height, least), width, height, design.transform().degrees(),
                1 / scale);
    }

    /** Where a handle is drawn. */
    public Point at(Handle handle) {
        double reach = handle == Handle.TURN ? TURN_PIXELS * pixel : 0;
        return place(across(handle) * halfWidth, down(handle) * (halfHeight + reach));
    }

    /** The corners, in turn from the top left one. */
    public List<Point> corners() {
        return List.of(at(Handle.TOP_LEFT), at(Handle.TOP_RIGHT), at(Handle.BOTTOM_RIGHT), at(Handle.BOTTOM_LEFT));
    }

    public Optional<Handle> handleAt(Point point) {
        Point local = local(point.x() - middle.x(), point.y() - middle.y());
        double reach = HANDLE_REACH_PIXELS * pixel;
        return ORDER.stream().filter(handle -> {
            double above = handle == Handle.TURN ? TURN_PIXELS * pixel : 0;
            return Math.abs(local.x() - across(handle) * halfWidth) <= reach
                    && Math.abs(local.y() - down(handle) * (halfHeight + above)) <= reach;
        }).findFirst();
    }

    public boolean contains(Point point) {
        Point local = local(point.x() - middle.x(), point.y() - middle.y());
        return Math.abs(local.x()) <= halfWidth && Math.abs(local.y()) <= halfHeight;
    }

    /**
     * A way of the mouse as the design has to take it, so that a handle of a frame that is drawn larger than its
     * design still changes the size as much as it is pulled.
     */
    Point onDesign(double dx, double dy) {
        Point local = local(dx, dy);
        double x = local.x() * realWidth / halfWidth;
        double y = local.y() * realHeight / halfHeight;
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return new Point(cos * x - sin * y, sin * x + cos * y);
    }

    /** -1 for a handle on the left, 1 on the right, 0 in the middle. */
    static int across(Handle handle) {
        return switch (handle) {
            case TOP_LEFT, LEFT, BOTTOM_LEFT -> -1;
            case TOP_RIGHT, RIGHT, BOTTOM_RIGHT -> 1;
            case TOP, BOTTOM, TURN -> 0;
        };
    }

    /** -1 for a handle at the top, 1 at the bottom, 0 in the middle. */
    static int down(Handle handle) {
        return switch (handle) {
            case TOP_LEFT, TOP, TOP_RIGHT, TURN -> -1;
            case BOTTOM_LEFT, BOTTOM, BOTTOM_RIGHT -> 1;
            case LEFT, RIGHT -> 0;
        };
    }

    private Point place(double right, double below) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return new Point(middle.x() + cos * right - sin * below, middle.y() + sin * right + cos * below);
    }

    /** A way in the hoop, seen along the sides of the frame. */
    private Point local(double dx, double dy) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return new Point(cos * dx + sin * dy, -sin * dx + cos * dy);
    }
}
