// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Which parts lie completely apart. Each part has the convex hull of its stitches, widened by
 * {@link StartingValues#GROUP_MARGIN_MM}. Parts whose widened hulls touch are one group, a group has the hull of all
 * its parts, and groups that touch become one, until no two do.
 *
 * <p>Only sums and products of {@code double} are used, so the answer is the same on every computer.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Groups {
    /** Hulls that are this close touch, because each of them is widened. The rest is for rounding, on the safe side. */
    private static final double REACH_MM = 2 * StartingValues.GROUP_MARGIN_MM + 1e-6;

    /**
     * A group of parts.
     *
     * @param hull  the corners of its hull, in turn
     * @param parts the numbers of its parts
     */
    private record Group(List<Point> hull, List<Integer> parts, double minX, double minY, double maxX, double maxY) {
        static Group of(List<Point> points, List<Integer> parts) {
            List<Point> hull = corners(points);
            return new Group(hull, parts,
                    hull.stream().mapToDouble(Point::x).min().orElseThrow(),
                    hull.stream().mapToDouble(Point::y).min().orElseThrow(),
                    hull.stream().mapToDouble(Point::x).max().orElseThrow(),
                    hull.stream().mapToDouble(Point::y).max().orElseThrow());
        }

        Group join(Group other) {
            List<Point> points = new ArrayList<>(hull);
            points.addAll(other.hull);
            List<Integer> both = new ArrayList<>(parts);
            both.addAll(other.parts);
            return of(points, both);
        }
    }

    /**
     * For each block, the number of its group. A block that sews nothing has a number of its own.
     */
    static int[] of(List<StitchBlock> blocks) {
        List<Group> groups = new ArrayList<>();
        Point needle = null;
        for (int i = 0; i < blocks.size(); i++) {
            List<Point> points = new ArrayList<>();
            for (Command command : blocks.get(i).commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    // Also the way there, which may come from the part before.
                    if (needle != null) {
                        points.add(needle);
                    }
                    points.add(to);
                    needle = to;
                } else if (command instanceof Command.Jump(Point to)) {
                    needle = to;
                }
            }
            if (!points.isEmpty()) {
                groups.add(Group.of(points, List.of(i)));
            }
        }
        join(groups);
        int[] group = new int[blocks.size()];
        Arrays.setAll(group, i -> -1 - i);
        for (int number = 0; number < groups.size(); number++) {
            for (int part : groups.get(number).parts()) {
                group[part] = number;
            }
        }
        return group;
    }

    /** Joins groups that touch until none do. A joined group is larger, so it is compared with all again. */
    private static void join(List<Group> groups) {
        boolean joined = true;
        while (joined) {
            joined = false;
            for (int i = 0; i < groups.size(); i++) {
                for (int j = groups.size() - 1; j > i; j--) {
                    if (touch(groups.get(i), groups.get(j))) {
                        groups.set(i, groups.get(i).join(groups.remove(j)));
                        joined = true;
                    }
                }
            }
        }
    }

    private static boolean touch(Group a, Group b) {
        if (a.minX - b.maxX > REACH_MM || b.minX - a.maxX > REACH_MM
                || a.minY - b.maxY > REACH_MM || b.minY - a.maxY > REACH_MM) {
            return false;
        }
        // One inside of the other, or else their edges come closest, or cross.
        return inside(a.hull.getFirst(), b.hull) || inside(b.hull.getFirst(), a.hull)
                || near(a.hull, b.hull) || near(b.hull, a.hull);
    }

    /** Whether a point is inside of a hull that has an area. */
    private static boolean inside(Point point, List<Point> hull) {
        if (hull.size() < 3) {
            return false;
        }
        for (int i = 0; i < hull.size(); i++) {
            if (turn(hull.get(i), hull.get((i + 1) % hull.size()), point) < 0) {
                return false;
            }
        }
        return true;
    }

    /** Whether a corner of one hull is within reach of an edge of the other, or two edges cross. */
    private static boolean near(List<Point> one, List<Point> other) {
        // The last bit covers rounding.
        double limit = REACH_MM * REACH_MM + 1e-9;
        for (int i = 0; i < other.size(); i++) {
            Point from = other.get(i);
            Point to = other.get((i + 1) % other.size());
            for (int j = 0; j < one.size(); j++) {
                Point corner = one.get(j);
                Point next = one.get((j + 1) % one.size());
                if (squared(corner, from, to) <= limit
                        || turn(from, to, corner) * turn(from, to, next) < 0
                        && turn(corner, next, from) * turn(corner, next, to) < 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Positive when the way from a over b to c turns one way, negative the other way, 0 when it is straight. */
    private static double turn(Point a, Point b, Point c) {
        return (b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x());
    }

    /** The square of the distance from p to the line from a to b. */
    private static double squared(Point p, Point a, Point b) {
        double x = b.x() - a.x();
        double y = b.y() - a.y();
        double length = x * x + y * y;
        double share = length == 0 ? 0 : Math.clamp(((p.x() - a.x()) * x + (p.y() - a.y()) * y) / length, 0, 1);
        double offX = p.x() - a.x() - share * x;
        double offY = p.y() - a.y() - share * y;
        return offX * offX + offY * offY;
    }

    /** The corners of the convex hull, with positive turns, by Andrew's monotone chain. */
    private static List<Point> corners(List<Point> points) {
        List<Point> sorted = points.stream()
                .sorted(Comparator.comparingDouble(Point::x).thenComparingDouble(Point::y))
                .distinct()
                .toList();
        if (sorted.size() < 3) {
            return sorted;
        }
        List<Point> hull = new ArrayList<>(chain(sorted));
        hull.removeLast();
        List<Point> back = chain(sorted.reversed());
        hull.addAll(back.subList(0, back.size() - 1));
        return hull;
    }

    private static List<Point> chain(List<Point> sorted) {
        List<Point> chain = new ArrayList<>();
        for (Point point : sorted) {
            while (chain.size() > 1 && turn(chain.get(chain.size() - 2), chain.getLast(), point) <= 0) {
                chain.removeLast();
            }
            chain.add(point);
        }
        return chain;
    }
}
