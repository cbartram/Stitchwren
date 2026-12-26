// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import javax.imageio.ImageIO;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Writes pictures of designs in the hoop.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Pictures {
    private static final double MARGIN_MM = 5;
    private static final double MAX_PIXELS = 100_000_000;
    private static final int FABRIC = 0xF7F5F0;

    /** Draws the whole sewing field, or more when the design sticks out of it. */
    public static void write(Path file, StitchPlan plan, Bounds field, double pixelsPerMm, boolean showJumps)
            throws IOException {
        Bounds sewn = plan.bounds().orElse(field);
        Bounds area = new Bounds(Math.min(field.minX(), sewn.minX()) - MARGIN_MM,
                Math.min(field.minY(), sewn.minY()) - MARGIN_MM,
                Math.max(field.maxX(), sewn.maxX()) + MARGIN_MM,
                Math.max(field.maxY(), sewn.maxY()) + MARGIN_MM);
        if (area.width() * pixelsPerMm * area.height() * pixelsPerMm > MAX_PIXELS) {
            throw new IOException("The picture would be too large. Use a smaller scale.");
        }
        RenderOptions options = new RenderOptions(FABRIC, Optional.of(field), showJumps);
        ImageIO.write(PlanRenderer.render(PreparedPlan.of(plan), PixelArea.covering(area, pixelsPerMm), options),
                "png", file.toFile());
    }
}
