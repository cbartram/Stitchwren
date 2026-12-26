// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Bounds;
import java.util.Objects;
import java.util.Optional;

/**
 * @param background the fabric color as 0xRRGGBB
 * @param field      the sewing field to outline, in millimeters
 * @param showJumps  whether to draw the loose thread of jumps that aren't trimmed
 */
public record RenderOptions(int background, Optional<Bounds> field, boolean showJumps) {
    public RenderOptions {
        Objects.requireNonNull(field, "field");
    }
}
