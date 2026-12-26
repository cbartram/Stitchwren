// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Bounds;
import java.util.Objects;
import java.util.Optional;

/**
 * @param area       the part of the hoop to draw, in millimeters
 * @param background the fabric color as 0xRRGGBB
 * @param field      the sewing field to outline
 * @param showJumps  whether to draw the loose thread of jumps that aren't trimmed
 */
public record RenderOptions(Bounds area, double pixelsPerMm, int background, Optional<Bounds> field,
                            boolean showJumps) {
    public RenderOptions {
        Objects.requireNonNull(area, "area");
        Objects.requireNonNull(field, "field");
        if (!(pixelsPerMm > 0) || !Double.isFinite(pixelsPerMm)) {
            throw new IllegalArgumentException("Pixels per millimeter must be positive");
        }
    }

    public int widthPx() {
        return Math.max(1, (int) Math.ceil(area.width() * pixelsPerMm));
    }

    public int heightPx() {
        return Math.max(1, (int) Math.ceil(area.height() * pixelsPerMm));
    }
}
