// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import java.time.Duration;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The values of the rules that are not limits of one machine. They are starting values, to be tuned with sew outs.
 * Limits of a machine come from its profile.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StartingValues {
    /** A longer stitch can snag. */
    public static final double LONG_STITCH_MM = 12.1;
    /** A stitch under this length is short. */
    public static final double SHORT_STITCH_MM = 0.3;
    /** This many short stitches in a row are a problem. */
    public static final int SHORT_STITCHES_IN_A_ROW = 3;
    /**
     * Short stitches that start or end within this much thread of the end of an unbroken line of stitches tie the
     * thread off. They are never counted or merged.
     */
    public static final double TIE_OFF_REACH_MM = 1.5;
    /**
     * The hull around the stitches of a part is widened by this much. Only parts whose widened hulls don't touch, so
     * that are more than twice as far apart, may change places.
     */
    public static final double GROUP_MARGIN_MM = 3;
    /** Shrink to fit keeps at least this share of the size, because the stitches get denser. */
    public static final double SMALLEST_SHRINK_SCALE = 0.9;
    /** The longest file name, without its extension. */
    public static final int LONGEST_NAME = 64;
    /**
     * How long one thread change takes, from the stop of the machine to its next start. This is a guess that nobody
     * has measured yet. Only the estimate of the sewing time uses it.
     */
    public static final Duration THREAD_CHANGE = Duration.ofSeconds(60);
}
