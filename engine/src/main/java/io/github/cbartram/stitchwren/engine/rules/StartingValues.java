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
     * A lock of the finishing takes up all of {@link #TIE_OFF_REACH_MM}, and a file doesn't say that it was added. So
     * behind such a lock one run of at most this many short stitches still ties the thread off. It is the smallest run
     * that counts anywhere else, and it puts no more than two needle points into one hole. Anything longer may be a
     * lump.
     */
    public static final int TIE_OFF_STITCHES_BEHIND_A_LOCK = 3;
    /**
     * Each short stitch of such a tie off behind a lock is at least this long, which is a diagonal step of a file. A
     * stitch of one straight step of 0.1 mm, or of no length, may belong to a lump.
     */
    public static final double SHORTEST_TIE_OFF_STITCH_MM = 0.14;
    /**
     * How long the small stitches of a new lock are. It is twice {@link #SHORT_STITCH_MM}, so rounding to a file never
     * makes them short, and short enough to disappear in the stitch that they lie on.
     */
    public static final double LOCK_STITCH_MM = 0.6;
    /**
     * A line that never gets this far from its end can't hold a lock that stays on it. Above
     * {@link #SHORT_STITCH_MM} by more than rounding can take away.
     */
    public static final double SHORTEST_LOCK_STITCH_MM = 0.4;
    /**
     * The longest stitch that counts as part of a lock. Programs lock with stitches under 1 mm, or with half of a
     * running stitch, which is up to this much. A longer back and forth is taken for sewing, and the end gets a lock.
     */
    public static final double LONGEST_LOCK_STITCH_MM = 1.5;
    /**
     * A new way of the needle that is longer than this leaves a loose thread that a person may snip, so both sides of
     * it are locked. Under it there is nothing to get scissors under.
     */
    public static final double LOCK_JUMP_MM = 1;
    /**
     * A new jump that is longer than this gets a trim. A shorter thread hardly snags, and each trim takes the machine
     * a few seconds.
     */
    public static final double TRIM_JUMP_MM = 3;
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
