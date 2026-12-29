// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Keeps every transform of this package inside of the limits, whatever numbers come in. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Limits {
    private static final long FARTHEST_MICRONS = (long) (StartingValues.FARTHEST_ARRANGE_MOVE_MM * 1000);
    private static final long MICRONS_PER_STEP = 100;

    /** A number as it is, or the other one when it isn't a finite number. */
    static double finite(double value, double otherwise) {
        return Double.isFinite(value) ? value : otherwise;
    }

    /** A scale that a person may set, in whole millionths. No number gives the other one. */
    static double scale(double scale, double otherwise) {
        return millionths(Math.clamp(Double.isNaN(scale) ? otherwise : scale,
                StartingValues.SMALLEST_SCALE, StartingValues.LARGEST_SCALE));
    }

    /**
     * A scale in whole millionths, as the angle is kept in thousandths of a degree. So the noise of a calculation
     * never turns 1 into something beside it.
     */
    static double millionths(double scale) {
        return Math.rint(scale * 1e6) / 1e6;
    }

    /** The move rounded to whole steps, halves to even, as the generate step does it. */
    static long onStep(long microns) {
        return (long) Math.rint((double) microns / MICRONS_PER_STEP) * MICRONS_PER_STEP;
    }

    /** The transform moved by millimeters, without rounding to steps, and no farther than a person may move. */
    static Transform shifted(Transform transform, double dx, double dy) {
        return new Transform(move(transform.xMicrons(), dx), move(transform.yMicrons(), dy),
                transform.milliDegrees(), transform.mirrored(), transform.scale());
    }

    private static long move(long microns, double by) {
        double shift = Math.clamp(finite(by, 0) * 1000, -4.0 * FARTHEST_MICRONS, 4.0 * FARTHEST_MICRONS);
        return Math.clamp(microns + (long) Math.rint(shift), -FARTHEST_MICRONS, FARTHEST_MICRONS);
    }

    /**
     * The transform moved by whole steps of 0.1 mm, so that the written design moves by exactly as much. No steps
     * leave it as it is.
     */
    static Transform moved(Transform transform, long stepsX, long stepsY) {
        if (stepsX == 0 && stepsY == 0) {
            return transform;
        }
        Transform on = new Transform(onStep(transform.xMicrons()), onStep(transform.yMicrons()),
                transform.milliDegrees(), transform.mirrored(), transform.scale());
        return shifted(on, stepsX / 10.0, stepsY / 10.0);
    }

    /**
     * As much of a move that several designs share as leaves each of them within the farthest move, so that they keep
     * their places to each other. A design that is beyond it already is never taken farther.
     */
    static double common(Iterable<Transform> transforms, Axis axis, double by) {
        double low = Double.NEGATIVE_INFINITY;
        double high = Double.POSITIVE_INFINITY;
        for (Transform transform : transforms) {
            double at = axis == Axis.X ? transform.x() : transform.y();
            low = Math.max(low, -StartingValues.FARTHEST_ARRANGE_MOVE_MM - at);
            high = Math.min(high, StartingValues.FARTHEST_ARRANGE_MOVE_MM - at);
        }
        return Math.clamp(finite(by, 0), Math.min(low, 0), Math.max(high, 0));
    }

    /**
     * A move in steps, held back so that what fits into the field stays in it.
     *
     * @param min the low edge of what the needle reaches, before the move
     * @param max the high edge
     * @param limit the farthest step from the middle that the field holds
     */
    static long keptInside(long move, long min, long max, long limit) {
        long low = -limit - min;
        long high = limit - max;
        return low <= high ? Math.clamp(move, low, high) : move;
    }
}
