// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;
import java.util.List;

/**
 * The numbers that are shown for a design and can be typed. They are the values as designed, before rounding to steps
 * of 0.1 mm, so a written file can differ from them by up to 0.1 mm. Whether a design is inside of the field is asked
 * with {@link Outline#inside}, never with these.
 *
 * @param xMm      the reference point, to the right of the middle of the hoop
 * @param yMm      the reference point, down from the middle of the hoop
 * @param widthMm  of the upright area around the design, also when it is turned
 * @param heightMm of that area
 * @param degrees  the angle, clockwise, or 0 for several designs
 */
public record Values(double xMm, double yMm, double widthMm, double heightMm, double degrees) {
    public static Values of(Placed design, Reference reference) {
        return of(design.outline().exact(design.transform()), reference, design.transform().degrees());
    }

    /** The position and size of the area around several designs. */
    public static Values of(List<Placed> selection, Reference reference) {
        return of(area(selection), reference, selection.size() == 1 ? selection.getFirst().transform().degrees() : 0);
    }

    static Bounds area(List<Placed> selection) {
        return selection.stream()
                .map(design -> design.outline().exact(design.transform()))
                .reduce((a, b) -> new Bounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()),
                        Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY())))
                .orElseThrow(() -> new IllegalArgumentException("No design is selected"));
    }

    private static Values of(Bounds area, Reference reference, double degrees) {
        Point at = reference.of(area);
        return new Values(at.x(), at.y(), area.width(), area.height(), degrees);
    }
}
