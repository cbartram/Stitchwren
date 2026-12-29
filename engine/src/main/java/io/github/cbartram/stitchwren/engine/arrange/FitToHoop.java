// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Grows or shrinks one or several designs so that they just fit into the field, and puts them into the middle. Several
 * designs are scaled like one picture, so that they keep their places to each other. Each is then written in steps of
 * 0.1 mm on its own, so designs that touched can overlap by up to 0.2 mm afterwards.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class FitToHoop {
    private static final int TRIES = 50;
    /**
     * Where the next factor lies between one that fits and one that doesn't. Not quite half, because halves give round
     * factors, at which stitches land exactly between two steps, where a written design can be a step larger than at
     * the factors just beside.
     */
    private static final double SPLIT = 0.4986;

    /**
     * The outcome.
     *
     * @param transforms of the designs, in their order
     * @param factor     how much larger they are than before. Each design has its own scale, which {@link Density}
     *                   judges
     * @param fits       false when the limits of the scale don't let them fit. They are then left as they were
     */
    public record Result(List<Transform> transforms, double factor, boolean fits) {
    }

    public static Result fit(List<Placed> selection, Field field) {
        if (selection.isEmpty()) {
            return new Result(List.of(), 1, true);
        }
        double smallest = 0;
        double largest = Double.POSITIVE_INFINITY;
        for (Placed design : selection) {
            smallest = Math.max(smallest, StartingValues.SMALLEST_SCALE / design.transform().scale());
            largest = Math.min(largest, StartingValues.LARGEST_SCALE / design.transform().scale());
        }
        List<Transform> best = smallest <= largest ? scaled(selection, smallest, field) : null;
        if (best == null || !inside(selection, best, field)) {
            return new Result(Placed.transforms(selection), 1, false);
        }
        double factor = smallest;
        List<Transform> most = scaled(selection, largest, field);
        if (inside(selection, most, field)) {
            return new Result(most, largest, true);
        }
        double tooLarge = largest;
        for (int i = 0; i < TRIES; i++) {
            double middle = factor + (tooLarge - factor) * SPLIT;
            List<Transform> next = scaled(selection, middle, field);
            if (inside(selection, next, field)) {
                factor = middle;
                best = next;
            } else {
                tooLarge = middle;
            }
        }
        return new Result(best, factor, true);
    }

    /** The designs scaled around the middle of the places that they turn around, then centered. */
    private static List<Transform> scaled(List<Placed> selection, double factor, Field field) {
        List<Point> places = selection.stream()
                .map(design -> design.transform().apply(design.outline().center(), design.outline().center()))
                .toList();
        double x = places.stream().mapToDouble(Point::x).average().orElseThrow();
        double y = places.stream().mapToDouble(Point::y).average().orElseThrow();
        List<Placed> next = new ArrayList<>();
        for (int i = 0; i < selection.size(); i++) {
            Placed design = selection.get(i);
            Point place = places.get(i);
            Transform transform = design.transform()
                    .scaledTo(Limits.scale(design.transform().scale() * factor, design.transform().scale()));
            next.add(design.with(Limits.shifted(transform,
                    x + factor * (place.x() - x) - place.x(), y + factor * (place.y() - y) - place.y())));
        }
        return Align.center(next, field);
    }

    private static boolean inside(List<Placed> selection, List<Transform> transforms, Field field) {
        for (int i = 0; i < selection.size(); i++) {
            if (!selection.get(i).outline().inside(transforms.get(i), field)) {
                return false;
            }
        }
        return true;
    }
}
