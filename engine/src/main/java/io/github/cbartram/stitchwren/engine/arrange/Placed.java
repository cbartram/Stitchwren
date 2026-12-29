// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.List;
import java.util.Objects;

/**
 * One design in the hoop: its shape and where it is. Operations on several take a list of these and give their new
 * transforms in the same order.
 */
public record Placed(Outline outline, Transform transform) {
    public Placed {
        Objects.requireNonNull(outline, "outline");
        Objects.requireNonNull(transform, "transform");
    }

    public Placed with(Transform next) {
        return new Placed(outline, next);
    }

    /** See {@link Outline#bounds}. */
    public Bounds bounds() {
        return outline.bounds(transform);
    }

    /** See {@link Outline#inside}. */
    public boolean inside(Field field) {
        return outline.inside(transform, field);
    }

    Steps sewnSteps() {
        return outline.sewnSteps(transform);
    }

    Steps reachSteps() {
        return outline.reachSteps(transform);
    }

    static Steps sewnSteps(List<Placed> designs) {
        return designs.stream().map(Placed::sewnSteps).reduce(Steps::union).orElseThrow();
    }

    static Steps reachSteps(List<Placed> designs) {
        return designs.stream().map(Placed::reachSteps).reduce(Steps::union).orElseThrow();
    }

    static List<Transform> transforms(List<Placed> designs) {
        return designs.stream().map(Placed::transform).toList();
    }
}
