// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * What a typed number does. A value that was typed is read back by {@link Values} as it was typed, unless a limit
 * stopped it. A value that is no number changes nothing. The written design is within 0.1 mm of a typed value.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TypedValues {
    /** Moves one or several designs so that the reference point of their area is at this x. */
    public static List<Transform> x(List<Placed> selection, Reference reference, double mm) {
        return position(selection, reference, Axis.X, mm);
    }

    /** The same for y. */
    public static List<Transform> y(List<Placed> selection, Reference reference, double mm) {
        return position(selection, reference, Axis.Y, mm);
    }

    /** Scales so that the design is this wide. The reference point stays. */
    public static Transform width(Placed design, Reference reference, double mm) {
        double full = design.outline().exact(design.transform().scaledTo(1)).width();
        return full > 0 ? scale(design, reference, mm / full) : design.transform();
    }

    /** Scales so that the design is this high. The reference point stays. */
    public static Transform height(Placed design, Reference reference, double mm) {
        double full = design.outline().exact(design.transform().scaledTo(1)).height();
        return full > 0 ? scale(design, reference, mm / full) : design.transform();
    }

    /** Sets the scale, 1 for the size as read, within the limits. The reference point stays. */
    public static Transform scale(Placed design, Reference reference, double scale) {
        if (Double.isNaN(scale) || Limits.millionths(scale) == design.transform().scale()) {
            return design.transform();
        }
        Transform scaled = design.transform().scaledTo(Limits.scale(scale, design.transform().scale()));
        Point before = reference.of(design.outline().exact(design.transform()));
        Point after = reference.of(design.outline().exact(scaled));
        return Limits.shifted(scaled, before.x() - after.x(), before.y() - after.y());
    }

    /** Turns to this angle, clockwise, around the middle of the design. */
    public static Transform degrees(Placed design, double degrees) {
        return Double.isFinite(degrees) ? design.transform().turnedTo(degrees) : design.transform();
    }

    private static List<Transform> position(List<Placed> selection, Reference reference, Axis axis, double mm) {
        if (selection.isEmpty() || !Double.isFinite(mm)) {
            return Placed.transforms(selection);
        }
        Point now = reference.of(Values.area(selection));
        double by = Limits.common(Placed.transforms(selection), axis, mm - (axis == Axis.X ? now.x() : now.y()));
        List<Placed> moved = shifted(selection, axis, by);
        return Placed.transforms(untied(moved, reference, axis, mm));
    }

    private static List<Placed> shifted(List<Placed> designs, Axis axis, double mm) {
        return designs.stream()
                .map(design -> design.with(Limits.shifted(design.transform(),
                        axis == Axis.X ? mm : 0, axis == Axis.Y ? mm : 0)))
                .toList();
    }

    /**
     * An edge that was typed in whole steps is written at that step, so that an edge of the field that was typed is
     * not missed. It can only be a step off when the move stands exactly between two steps, and then a move of a
     * thousandth of a millimeter decides it.
     */
    private static List<Placed> untied(List<Placed> designs, Reference reference, Axis axis, double mm) {
        int side = reference.side(axis);
        double step = Math.rint(mm * 10);
        if (side == 0 || Math.abs(mm * 10 - step) > 1e-6 || writtenAt(designs, reference, axis) == step) {
            return designs;
        }
        for (double nudge : new double[] {-0.001, 0.001}) {
            List<Placed> next = shifted(designs, axis, nudge);
            if (writtenAt(next, reference, axis) == step) {
                return next;
            }
        }
        return designs;
    }

    /** The step of an edge of the written designs. */
    private static double writtenAt(List<Placed> designs, Reference reference, Axis axis) {
        Point point = reference.of(Placed.sewnSteps(designs).toBounds());
        return Math.rint((axis == Axis.X ? point.x() : point.y()) * 10);
    }
}
