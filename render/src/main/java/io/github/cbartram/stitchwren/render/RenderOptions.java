// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Bounds;
import java.util.Objects;
import java.util.Optional;

/**
 * @param background the fabric color as 0xRRGGBB
 * @param field      the sewing field to outline, in millimeters
 * @param showJumps  whether to draw the loose thread of jumps that aren't trimmed
 * @param flat       whether threads are thin flat lines at every size, which shows single stitches
 */
public record RenderOptions(int background, Optional<Bounds> field, boolean showJumps, boolean flat) {
    public RenderOptions {
        Objects.requireNonNull(field, "field");
    }

    /** With threads that get light and shadow where they are wide enough. */
    public RenderOptions(int background, Optional<Bounds> field, boolean showJumps) {
        this(background, field, showJumps, false);
    }
}
