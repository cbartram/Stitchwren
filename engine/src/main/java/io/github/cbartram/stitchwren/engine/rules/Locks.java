// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Point;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The lock at an end of a line of stitches, which keeps the thread from coming undone. A line is given as its needle
 * points, from the end that is meant inwards. Positions count as a machine file holds them, in steps of 0.1 mm.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Locks {
    private static final double LONGEST = StartingValues.LONGEST_LOCK_STITCH_MM * 10;
    private static final double REACH = StartingValues.TIE_OFF_REACH_MM * 10;
    private static final double STEP = StartingValues.LOCK_STITCH_MM * 10;
    private static final double SHORTEST_STEP = StartingValues.SHORTEST_LOCK_STITCH_MM * 10;
    /** The most that rounding the far end of a stitch to whole steps can add to its length. */
    private static final double ROUNDING = Math.sqrt(0.5);

    /** How many stitches a lock of the finishing has. */
    public static final int STITCHES = 4;

    /**
     * Whether the end is locked. It is when four small stitches go back over themselves: they end in the very hole that
     * they started in, and the third ends where the first did. Each is at most
     * {@link StartingValues#LONGEST_LOCK_STITCH_MM} long, and the first begins within
     * {@link StartingValues#TIE_OFF_REACH_MM} of thread from the end.
     *
     * <p>This is how the thread of a lock moves. A satin moves on with each row, and a line of short stitches only goes
     * forward, so neither is ever taken for one, however close its holes lie. Everything that isn't sure to be a lock
     * counts as open, because a second lock does no harm and an end without one comes undone.
     */
    public static boolean locked(List<Point> line) {
        return lockedFrom(line) >= 0;
    }

    /**
     * Whether the line begins with stitches as the finishing sews them for a lock: from the end to one other hole and
     * back, twice, with stitches of {@link StartingValues#SHORTEST_LOCK_STITCH_MM} to
     * {@link StartingValues#LOCK_STITCH_MM}, which rounding to a file can make a little longer. A file has no mark for
     * an added lock, so this is all that shows one.
     */
    static boolean beginsAsAdded(List<Point> line) {
        if (line.size() <= STITCHES || !backAndForth(line, 0) || !Grid.same(line.get(0), line.get(2))) {
            return false;
        }
        double length = Grid.length(line.get(0), line.get(1));
        return length >= SHORTEST_STEP && length <= STEP + ROUNDING;
    }

    /** The first needle point of the lock at the start of the line, or -1 when it has none. See {@link #locked}. */
    static int lockedFrom(List<Point> line) {
        double before = 0;
        for (int first = 0; first + 4 < line.size() && before < REACH; first++) {
            if (backAndForth(line, first)) {
                return first;
            }
            before += Grid.length(line.get(first), line.get(first + 1));
        }
        return -1;
    }

    /** Whether the four stitches from this point on go back over themselves. */
    private static boolean backAndForth(List<Point> line, int first) {
        for (int i = first + 1; i <= first + 4; i++) {
            double length = Grid.length(line.get(i - 1), line.get(i));
            if (length == 0 || length > LONGEST) {
                return false;
            }
        }
        return Grid.same(line.get(first), line.get(first + 4)) && Grid.same(line.get(first + 1), line.get(first + 3));
    }

    /**
     * Where the small stitches of a lock go from the end of the line and back: the place on the line that is
     * {@link StartingValues#LOCK_STITCH_MM} away from the end. A line that never gets that far gives its farthest
     * point. Empty when even that is nearer than {@link StartingValues#SHORTEST_LOCK_STITCH_MM}, so that there is
     * nothing to sew a lock along.
     *
     * <p>The place lies between two needle points of the line, so the lock stays inside of what the line sews.
     */
    public static Optional<Point> towards(List<Point> line) {
        double endX = Grid.units(line.getFirst().x());
        double endY = Grid.units(line.getFirst().y());
        Point farthest = null;
        double reach = 0;
        for (int i = 1; i < line.size(); i++) {
            Point next = line.get(i);
            double distance = Grid.length(line.getFirst(), next);
            if (distance >= STEP) {
                double x = Grid.units(line.get(i - 1).x());
                double y = Grid.units(line.get(i - 1).y());
                double alongX = Grid.units(next.x()) - x;
                double alongY = Grid.units(next.y()) - y;
                // The share of this stitch at which the distance from the end is one step.
                double a = alongX * alongX + alongY * alongY;
                double b = 2 * ((x - endX) * alongX + (y - endY) * alongY);
                double c = (x - endX) * (x - endX) + (y - endY) * (y - endY) - STEP * STEP;
                double share = (-b + Math.sqrt(b * b - 4 * a * c)) / (2 * a);
                return Optional.of(new Point(Math.round(x + alongX * share) / 10.0,
                        Math.round(y + alongY * share) / 10.0));
            }
            if (distance > reach) {
                farthest = next;
                reach = distance;
            }
        }
        return reach >= SHORTEST_STEP ? Optional.of(farthest) : Optional.empty();
    }
}
