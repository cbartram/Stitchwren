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
    /**
     * The smallest scale that a person may set. At a fifth of the size there are 25 times as many stitches on the same
     * fabric, which is a hard knot that breaks needles.
     */
    public static final double SMALLEST_SCALE = 0.2;
    /**
     * The largest scale that a person may set. At five times the size the rows stand so far apart that the fabric shows,
     * and most stitches are longer than a machine sews well.
     */
    public static final double LARGEST_SCALE = 5;
    /**
     * Below this scale the stitches are so much closer that a sew out can easily fail. Between it and
     * {@link #SMALLEST_SHRINK_SCALE} there is a warning.
     */
    public static final double STRONG_WARNING_SHRINK_SCALE = 0.8;
    /** Above this scale the stitches are further apart by enough for a warning, as much as shrink to fit may do. */
    public static final double LARGEST_FINE_GROW_SCALE = 1.1;
    /** Above this scale gaps between the rows are likely, so the warning is strong. */
    public static final double STRONG_WARNING_GROW_SCALE = 1.25;
    /**
     * How far a design may be moved along each axis. A machine file can't hold a position beyond 1.6 m, so this reaches
     * every design that can be read back into the middle of the hoop.
     */
    public static final double FARTHEST_ARRANGE_MOVE_MM = 2_000;
    /** The room that is left between a newly added design and the ones beside it, so that they don't touch. */
    public static final double NEW_DESIGN_GAP_MM = 2;
    /** The longest file name, without its extension. */
    public static final int LONGEST_NAME = 64;
    /**
     * How long one thread change takes, from the stop of the machine to its next start. This is a guess that nobody
     * has measured yet. Only the estimate of the sewing time uses it.
     */
    public static final Duration THREAD_CHANGE = Duration.ofSeconds(60);
}
