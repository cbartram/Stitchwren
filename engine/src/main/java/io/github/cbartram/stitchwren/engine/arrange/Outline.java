// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What the shape of a design is, worked out once from the stitches as read, so that its place under any
 * {@link Transform} is known without going through all stitches again. An area has its extremes at corners of the
 * convex hull, so only those are moved.
 *
 * <p>It follows the generate step of the plan chain: a design turns, mirrors and scales around the middle of what it
 * sews, put on a step of 0.1 mm, and moves by whole steps.
 */
public final class Outline {
    private final List<Point> sewn;
    /** Also the jumps, because the hoop moves for them too. */
    private final List<Point> reached;
    private final Bounds source;
    private final Point center;

    private Outline(List<Point> sewn, List<Point> reached, Bounds source) {
        this.sewn = sewn;
        this.reached = reached;
        this.source = source;
        this.center = new Point(Math.rint((source.minX() + source.maxX()) / 2 * 10) / 10,
                Math.rint((source.minY() + source.maxY()) / 2 * 10) / 10);
    }

    /**
     * The outline of a design. This goes through all stitches, so keep the result.
     *
     * @param plan the stitches as read
     * @return empty when the design sews nothing, so that there is nothing to arrange
     */
    public static Optional<Outline> of(StitchPlan plan) {
        Optional<Bounds> bounds = plan.bounds();
        if (bounds.isEmpty()) {
            return Optional.empty();
        }
        List<Point> stitches = new ArrayList<>();
        List<Point> all = new ArrayList<>();
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        stitches.add(to);
                        all.add(to);
                    }
                    case Command.Jump(Point to) -> all.add(to);
                    case Command.Trim _ -> {
                    }
                }
            }
        }
        return Optional.of(new Outline(hull(stitches), hull(all), bounds.get()));
    }

    /** The area that gets sewn, as a file holds it, in steps of 0.1 mm. */
    public Bounds bounds(Transform transform) {
        return sewnSteps(transform).toBounds();
    }

    /** The area that the needle goes to, with jumps, as a file holds it. It decides whether the design fits. */
    public Bounds reach(Transform transform) {
        return reachSteps(transform).toBounds();
    }

    /** Whether every stitch and jump of the written design is inside of the sewing field. */
    public boolean inside(Transform transform, Field field) {
        Steps reach = reachSteps(transform);
        Steps limit = field.steps();
        return reach.minX() >= limit.minX() && reach.maxX() <= limit.maxX()
                && reach.minY() >= limit.minY() && reach.maxY() <= limit.maxY();
    }

    /** The corners of the convex hull of what is sewn, in turn, where the design is now. */
    public List<Point> hull(Transform transform) {
        return place(sewn, onSteps(transform));
    }

    /**
     * Whether a point is on the design, for picking it with the mouse.
     *
     * @param toleranceMm how far beside the hull still counts, which depends on the zoom
     */
    public boolean contains(Transform transform, Point point, double toleranceMm) {
        List<Point> hull = hull(transform);
        boolean left = false;
        boolean right = false;
        double nearest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < hull.size(); i++) {
            Point from = hull.get(i);
            Point to = hull.get((i + 1) % hull.size());
            double turn = turn(from, to, point);
            left |= turn < 0;
            right |= turn > 0;
            nearest = Math.min(nearest, distance(point, from, to));
        }
        return hull.size() > 2 && !(left && right) || nearest <= toleranceMm;
    }

    Steps sewnSteps(Transform transform) {
        return Steps.of(hull(transform));
    }

    Steps reachSteps(Transform transform) {
        return Steps.of(place(reached, onSteps(transform)));
    }

    /**
     * The area that gets sewn before anything is rounded to steps, with the move as the document holds it. Typed
     * values are about this area.
     */
    Bounds exact(Transform transform) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point point : place(sewn, transform)) {
            minX = Math.min(minX, point.x());
            minY = Math.min(minY, point.y());
            maxX = Math.max(maxX, point.x());
            maxY = Math.max(maxY, point.y());
        }
        return new Bounds(minX, minY, maxX, maxY);
    }

    /** The area of the stitches as read. */
    Bounds source() {
        return source;
    }

    /** What the design turns, mirrors and scales around. */
    Point center() {
        return center;
    }

    private List<Point> place(List<Point> points, Transform transform) {
        return points.stream().map(point -> transform.apply(point, center)).toList();
    }

    private static Transform onSteps(Transform transform) {
        return new Transform(Limits.onStep(transform.xMicrons()), Limits.onStep(transform.yMicrons()),
                transform.milliDegrees(), transform.mirrored(), transform.scale());
    }

    /** The corners of the convex hull, by Andrew's monotone chain. */
    private static List<Point> hull(List<Point> points) {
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
        return List.copyOf(hull);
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

    private static double turn(Point a, Point b, Point c) {
        return (b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x());
    }

    private static double distance(Point p, Point a, Point b) {
        double x = b.x() - a.x();
        double y = b.y() - a.y();
        double length = x * x + y * y;
        double share = length == 0 ? 0 : Math.clamp(((p.x() - a.x()) * x + (p.y() - a.y()) * y) / length, 0, 1);
        return Math.hypot(p.x() - a.x() - share * x, p.y() - a.y() - share * y);
    }
}
