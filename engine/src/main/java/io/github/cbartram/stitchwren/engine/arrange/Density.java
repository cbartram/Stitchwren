// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.engine.rules.StartingValues;

/**
 * What scaling does to the stitches of a design. Their number stays, so they get closer together when it shrinks and
 * further apart when it grows.
 *
 * @param spacingChange how much further apart neighboring stitches and rows are than as read, as a share: -0.1 is
 *                      10 % closer, 0.25 is 25 % further apart
 * @param level         how much this matters
 */
public record Density(double spacingChange, Level level) {
    public enum Level {
        FINE, WARNING, STRONG_WARNING
    }

    /** Absorbs rounding, so that a typed 90 % is still 90 %. */
    private static final double SLACK = 1e-9;

    public static Density at(double scale) {
        double size = Double.isFinite(scale) && scale > 0 ? scale : 1;
        Level level = Level.FINE;
        if (size < StartingValues.STRONG_WARNING_SHRINK_SCALE - SLACK
                || size > StartingValues.STRONG_WARNING_GROW_SCALE + SLACK) {
            level = Level.STRONG_WARNING;
        } else if (size < StartingValues.SMALLEST_SHRINK_SCALE - SLACK
                || size > StartingValues.LARGEST_FINE_GROW_SCALE + SLACK) {
            level = Level.WARNING;
        }
        return new Density(size - 1, level);
    }
}
