// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

/**
 * Where an object is, how it is turned and how large it is. A point is scaled, mirrored left to right and turned around
 * a middle, in this order, and then moved.
 *
 * <p>All values are absolute, so no rounding piles up. The move is kept in whole micrometers and the angle in whole
 * thousandths of a degree, so that taking a change back gives exactly the value from before.
 *
 * <p>A changed point is put together in whole nanometers: the middle, the way from it to the point after scaling,
 * mirroring and turning, and the move. The way doesn't depend on the move, so a move by whole steps of 0.1 mm moves
 * every point of a file by exactly as much. Where the way ends half a step between two, the noise of floating point
 * numbers is gone, and the file rounds it up wherever the object is.
 *
 * @param xMicrons     how far to the right
 * @param yMicrons     how far down
 * @param milliDegrees the angle, clockwise on screen, from 0 up to 360,000
 * @param mirrored     whether left and right are swapped before turning
 * @param scale        1 for the size as read, from {@link #MIN_SCALE} to {@link #MAX_SCALE}
 */
public record Transform(long xMicrons, long yMicrons, int milliDegrees, boolean mirrored, double scale) {
    /** A tenth and ten times the size. Anything beyond can't be meant. */
    public static final double MIN_SCALE = 0.1;
    public static final double MAX_SCALE = 10;
    /** Far outside of any hoop, along each axis. */
    public static final double FARTHEST_MOVE_MM = 10_000;

    private static final long FARTHEST_MOVE_MICRONS = (long) (FARTHEST_MOVE_MM * 1000);
    private static final double NANOMETERS_PER_MM = 1e6;
    private static final int FULL_TURN = 360_000;
    private static final int RIGHT_ANGLE = FULL_TURN / 4;

    public static final Transform IDENTITY = new Transform(0, 0, 0, false, 1);

    public Transform {
        milliDegrees = Math.floorMod(milliDegrees, FULL_TURN);
        // Asked this way round, so that a scale that is no number is refused too.
        if (!(scale >= MIN_SCALE && scale <= MAX_SCALE)) {
            throw new IllegalArgumentException("A scale of " + scale + " can't be meant");
        }
        requireNear(xMicrons);
        requireNear(yMicrons);
    }

    private static void requireNear(long microns) {
        if (microns < -FARTHEST_MOVE_MICRONS || microns > FARTHEST_MOVE_MICRONS) {
            throw new IllegalArgumentException("A move of " + microns / 1000.0 + " mm is far outside of any hoop");
        }
    }

    /** The move to the right in millimeters. */
    public double x() {
        return xMicrons / 1000.0;
    }

    /** The move down in millimeters. */
    public double y() {
        return yMicrons / 1000.0;
    }

    public double degrees() {
        return milliDegrees / 1000.0;
    }

    public boolean isIdentity() {
        return equals(IDENTITY);
    }

    public Transform movedTo(double x, double y) {
        return new Transform(thousandths(x), thousandths(y), milliDegrees, mirrored, scale);
    }

    public Transform movedBy(double dx, double dy) {
        return new Transform(xMicrons + thousandths(dx), yMicrons + thousandths(dy), milliDegrees, mirrored, scale);
    }

    public Transform turnedTo(double degrees) {
        return new Transform(xMicrons, yMicrons, angle(degrees), mirrored, scale);
    }

    public Transform turnedBy(double degrees) {
        return new Transform(xMicrons, yMicrons, milliDegrees + angle(degrees), mirrored, scale);
    }

    public Transform scaledTo(double next) {
        return new Transform(xMicrons, yMicrons, milliDegrees, mirrored, next);
    }

    /** Swaps left and right as seen on screen, also for an object that is turned. */
    public Transform mirroredLeftToRight() {
        return new Transform(xMicrons, yMicrons, -milliDegrees, !mirrored, scale);
    }

    /** Swaps top and bottom as seen on screen, also for an object that is turned. */
    public Transform mirroredTopToBottom() {
        return new Transform(xMicrons, yMicrons, FULL_TURN / 2 - milliDegrees, !mirrored, scale);
    }

    /**
     * Where a point goes. The identity returns the point itself.
     *
     * @param center what the object is turned, mirrored and scaled around
     */
    public Point apply(Point point, Point center) {
        if (isIdentity()) {
            return point;
        }
        if (milliDegrees == 0 && !mirrored && scale == 1) {
            return new Point(sum(point.x(), 0, xMicrons), sum(point.y(), 0, yMicrons));
        }
        double dx = (point.x() - center.x()) * scale;
        double dy = (point.y() - center.y()) * scale;
        if (mirrored) {
            dx = -dx;
        }
        double cos;
        double sin;
        if (milliDegrees % RIGHT_ANGLE == 0) {
            int quarter = milliDegrees / RIGHT_ANGLE;
            cos = quarter == 0 ? 1 : quarter == 2 ? -1 : 0;
            sin = quarter == 1 ? 1 : quarter == 3 ? -1 : 0;
        } else {
            double radians = StrictMath.toRadians(degrees());
            cos = StrictMath.cos(radians);
            sin = StrictMath.sin(radians);
        }
        return new Point(sum(center.x(), cos * dx - sin * dy, xMicrons),
                sum(center.y(), sin * dx + cos * dy, yMicrons));
    }

    /**
     * A position in millimeters, added up in whole nanometers. Adding 0 turns -0.0 into 0.0, which would else count as
     * another position.
     */
    private static double sum(double from, double way, long moveMicrons) {
        return (Math.rint(from * NANOMETERS_PER_MM) + Math.rint(way * NANOMETERS_PER_MM) + moveMicrons * 1000.0)
                / NANOMETERS_PER_MM + 0.0;
    }

    private static int angle(double degrees) {
        return (int) (thousandths(degrees % 360));
    }

    /** Rounds halves to even, so that a value and its negative round alike. */
    private static long thousandths(double value) {
        if (!(Math.abs(value) <= 2 * FARTHEST_MOVE_MM)) {
            throw new IllegalArgumentException("Not a number that can be meant: " + value);
        }
        return (long) Math.rint(value * 1000);
    }
}
