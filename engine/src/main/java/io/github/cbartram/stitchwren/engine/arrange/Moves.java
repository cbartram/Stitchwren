// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Transform;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Moves one or several designs together. Moves are whole steps of 0.1 mm, so that the written designs move by exactly
 * as much, and they keep their places to each other.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Moves {
    /**
     * The outcome of a move with snapping.
     *
     * @param transforms of the moved designs, in their order
     * @param dxMm       how far they moved
     * @param dyMm       how far down
     * @param guides     the lines that they are snapped to
     */
    public record Snapped(List<Transform> transforms, double dxMm, double dyMm, List<Guide> guides) {
    }

    private record Line(double at, boolean low, boolean middle, boolean high) {
    }

    /** Moves without snapping, as the arrow keys do. */
    public static List<Transform> by(List<Placed> selection, double dxMm, double dyMm) {
        return shift(selection, steps(selection, Axis.X, dxMm), steps(selection, Axis.Y, dyMm));
    }

    /**
     * Moves by the way that the mouse went, and snaps the area around the selection to the middle and the edges of the
     * field, and to the edges and middles of the other designs. Along each axis on its own, a snap never takes a
     * design out of the field that would be inside of it without the snap. No move at all, as after a click, changes
     * nothing and doesn't snap.
     *
     * @param selection the moved designs as they were when the drag began
     * @param others    the designs that stay
     * @param reachMm   how near a line has to be, which depends on the zoom. 0 turns snapping off
     */
    public static Snapped snapped(List<Placed> selection, double dxMm, double dyMm, List<Placed> others, Field field,
                                  double reachMm) {
        if (selection.isEmpty() || dxMm == 0 && dyMm == 0) {
            return new Snapped(Placed.transforms(selection), 0, 0, List.of());
        }
        long x = steps(selection, Axis.X, dxMm);
        long y = steps(selection, Axis.Y, dyMm);
        Steps sewn = Placed.sewnSteps(selection);
        List<Steps> reaches = selection.stream().map(Placed::reachSteps).toList();
        double near = reachMm > 0 ? reachMm * 10 : -1;
        List<Guide> guides = new ArrayList<>();
        long snapX = steps(selection, Axis.X, snap(Axis.X, x, sewn, reaches, others, field, near, guides) / 10.0);
        long snapY = steps(selection, Axis.Y, snap(Axis.Y, y, sewn, reaches, others, field, near, guides) / 10.0);
        return new Snapped(shift(selection, snapX, snapY), snapX / 10.0, snapY / 10.0, List.copyOf(guides));
    }

    static List<Transform> shift(List<Placed> selection, long x, long y) {
        return selection.stream().map(design -> Limits.moved(design.transform(), x, y)).toList();
    }

    private static long steps(List<Placed> selection, Axis axis, double mm) {
        return Math.round(Limits.common(Placed.transforms(selection), axis, mm) * 10);
    }

    /** The move along one axis after snapping, with the lines that it snapped to added to the guides. */
    private static long snap(Axis axis, long move, Steps sewn, List<Steps> reaches, List<Placed> others,
                             Field field, double near, List<Guide> guides) {
        long limit = field.steps().max(axis);
        List<Line> lines = lines(axis, others, limit);
        double low = sewn.min(axis) + move;
        double high = sewn.max(axis) + move;
        double[] features = {low, (low + high) / 2, high};
        double nearest = Double.POSITIVE_INFINITY;
        long best = move;
        for (Line line : lines) {
            boolean[] takes = {line.low(), line.middle(), line.high()};
            for (int i = 0; i < features.length; i++) {
                double away = Math.abs(line.at() - features[i]);
                if (!takes[i] || away > near || away >= nearest) {
                    continue;
                }
                // Halves round up, so that the outcome holds still while the mouse moves over a middle between two steps.
                long next = move + Math.round(line.at() - features[i]);
                if (pushesOut(axis, reaches, move, next, limit)) {
                    continue;
                }
                nearest = away;
                best = next;
            }
        }
        if (nearest < Double.POSITIVE_INFINITY) {
            double shift = best - move;
            for (Line line : lines) {
                boolean[] takes = {line.low(), line.middle(), line.high()};
                for (int i = 0; i < features.length; i++) {
                    Guide guide = new Guide(axis, line.at() / 10);
                    if (takes[i] && Math.abs(line.at() - features[i] - shift) <= 0.5 && !guides.contains(guide)) {
                        guides.add(guide);
                    }
                }
            }
        }
        return best;
    }

    /** Whether a design that is inside of the field along this axis after one move is outside of it after the other. */
    private static boolean pushesOut(Axis axis, List<Steps> reaches, long plain, long snapped, long limit) {
        return reaches.stream().anyMatch(reach -> inside(axis, reach, plain, limit)
                && !inside(axis, reach, snapped, limit));
    }

    private static boolean inside(Axis axis, Steps reach, long move, long limit) {
        return reach.min(axis) + move >= -limit && reach.max(axis) + move <= limit;
    }

    /** The lines that can be snapped to, those of the field first. */
    private static List<Line> lines(Axis axis, List<Placed> others, long limit) {
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(0, true, true, true));
        lines.add(new Line(-limit, true, false, false));
        lines.add(new Line(limit, false, false, true));
        for (Placed other : others) {
            Steps area = other.sewnSteps();
            for (double at : new double[] {area.min(axis), (area.min(axis) + area.max(axis)) / 2.0, area.max(axis)}) {
                lines.add(new Line(at, true, true, true));
            }
        }
        return lines;
    }
}
