// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Transform;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Lines designs up, spaces them and centers them. Everything is measured on the written designs, in whole steps of
 * 0.1 mm, so that aligned edges are the same in the file, and doing it twice changes nothing more.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Align {
    private static final int TRIES = 3;

    /** Lines the designs up with the area around all of them. */
    public static List<Transform> toEachOther(List<Placed> selection, Alignment alignment) {
        if (selection.isEmpty()) {
            return List.of();
        }
        // In the middle, a design can move the area around all of them by a step, so this goes on until nothing moves.
        List<Placed> designs = selection;
        for (int attempt = 0; attempt < TRIES; attempt++) {
            Steps all = Placed.sewnSteps(designs);
            List<Placed> next = designs.stream()
                    .map(design -> design.with(aligned(design, alignment, all, null)))
                    .toList();
            if (next.equals(designs)) {
                break;
            }
            designs = next;
        }
        return Placed.transforms(designs);
    }

    /** Lines each design up with the sewing field. A design that fits into the field stays in it. */
    public static List<Transform> toField(List<Placed> selection, Alignment alignment, Field field) {
        return selection.stream().map(design -> aligned(design, alignment, field.steps(), field.steps())).toList();
    }

    /**
     * Whether {@link #distribute} can space these designs: at least three, and narrow enough (or low enough) to lie
     * side by side between the outer edges of the first and the last along the axis.
     */
    public static boolean canDistribute(List<Placed> selection, Axis axis) {
        if (selection.size() < 3) {
            return false;
        }
        List<Steps> areas = selection.stream().map(Placed::sewnSteps).toList();
        return room(areas, order(areas, axis), axis) >= 0;
    }

    /**
     * Spaces designs so that they lie side by side with equal gaps, to a step. The first and the last along the axis,
     * by their middles, stay, the order stays, and doing it twice changes nothing more. Nothing changes when
     * {@link #canDistribute} says no.
     */
    public static List<Transform> distribute(List<Placed> selection, Axis axis) {
        List<Transform> result = new ArrayList<>(Placed.transforms(selection));
        if (!canDistribute(selection, axis)) {
            return List.copyOf(result);
        }
        List<Steps> areas = selection.stream().map(Placed::sewnSteps).toList();
        List<Integer> order = order(areas, axis);
        int count = order.size();
        double gap = (double) room(areas, order, axis) / (count - 1);
        long start = areas.get(order.getFirst()).min(axis);
        long before = 0;
        for (int place = 0; place < count; place++) {
            int i = order.get(place);
            Steps area = areas.get(i);
            if (place > 0 && place < count - 1) {
                long move = Math.round(start + before + place * gap) - area.min(axis);
                result.set(i, moved(selection.get(i), axis, move));
            }
            before += area.max(axis) - area.min(axis);
        }
        return List.copyOf(result);
    }

    /** The numbers of the designs, by their middles along the axis. */
    private static List<Integer> order(List<Steps> areas, Axis axis) {
        return IntStream.range(0, areas.size()).boxed()
                .sorted(Comparator.comparingLong((Integer i) -> areas.get(i).min(axis) + areas.get(i).max(axis)))
                .toList();
    }

    /** What is left for the gaps, in steps. Less than 0 when the designs don't fit side by side. */
    private static long room(List<Steps> areas, List<Integer> order, Axis axis) {
        long taken = areas.stream().mapToLong(area -> area.max(axis) - area.min(axis)).sum();
        return areas.get(order.getLast()).max(axis) - areas.get(order.getFirst()).min(axis) - taken;
    }

    /**
     * Puts the area around all the designs into the middle of the hoop. They keep their places to each other. When
     * they fit into the field with their jumps, they are inside of it afterwards.
     */
    public static List<Transform> center(List<Placed> selection, Field field) {
        if (selection.isEmpty()) {
            return List.of();
        }
        Steps sewn = Placed.sewnSteps(selection);
        Steps reach = Placed.reachSteps(selection);
        long x = toMiddle(Axis.X, sewn, reach, field.steps());
        long y = toMiddle(Axis.Y, sewn, reach, field.steps());
        return Moves.by(selection, x / 10.0, y / 10.0);
    }

    private static long toMiddle(Axis axis, Steps sewn, Steps reach, Steps field) {
        long middle = -(sewn.min(axis) + sewn.max(axis)) / 2;
        return Limits.keptInside(middle, reach.min(axis), reach.max(axis), field.max(axis));
    }

    private static Transform aligned(Placed design, Alignment alignment, Steps target, Steps field) {
        Axis axis = alignment.axis;
        Steps area = design.sewnSteps();
        long move = switch (alignment.side) {
            case -1 -> target.min(axis) - area.min(axis);
            case 1 -> target.max(axis) - area.max(axis);
            // Cut off toward 0, so that a design that can't be exactly in the middle doesn't go back and forth.
            default -> (target.min(axis) + target.max(axis) - area.min(axis) - area.max(axis)) / 2;
        };
        if (field != null) {
            Steps reach = design.reachSteps();
            move = Limits.keptInside(move, reach.min(axis), reach.max(axis), field.max(axis));
        }
        return moved(design, axis, move);
    }

    private static Transform moved(Placed design, Axis axis, long steps) {
        return Limits.moved(design.transform(), axis == Axis.X ? steps : 0, axis == Axis.Y ? steps : 0);
    }
}
