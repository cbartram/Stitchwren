// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.awt.image.BufferedImage;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The picture of the design on the page, on white paper.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TemplatePicture {
    static final double DOTS_PER_INCH = 300;
    /** A side of a picture has at most about this many pixels, which keeps a huge design from filling the memory. */
    private static final int LONGEST_SIDE = 3000;
    /** How much of its own color a pale thread keeps. */
    private static final double PALE = 0.4;
    /** Nothing is printed lighter than this, on a scale from black 0 to white 255, so that it shows on paper. */
    static final double LIGHTEST = 200;

    /** Which pixels show the design. It holds the whole width of the thread around the outer stitches. */
    static PixelArea area(Bounds design) {
        double half = PlanRenderer.THREAD_WIDTH_MM / 2;
        Bounds sewn = new Bounds(design.minX() - half, design.minY() - half, design.maxX() + half,
                design.maxY() + half);
        double longest = Math.max(sewn.width(), sewn.height());
        return PixelArea.covering(sewn, Math.min(DOTS_PER_INCH / 25.4, LONGEST_SIDE / longest));
    }

    /**
     * @param pale whether the colors are faded to save ink
     */
    public static BufferedImage render(StitchPlan plan, boolean pale) {
        StitchPlan printed = new StitchPlan(plan.blocks().stream()
                .map(block -> new StitchBlock(printed(block.thread(), pale), block.commands()))
                .toList());
        return PlanRenderer.render(PreparedPlan.of(printed), area(plan.bounds().orElseThrow()),
                new RenderOptions(0xFFFFFF, Optional.empty(), false));
    }

    private static ThreadColor printed(ThreadColor thread, boolean pale) {
        return new ThreadColor(printedRgb(thread.rgb(), pale), thread.name(), thread.brand(), thread.code());
    }

    /** The color that a thread is printed in. */
    static int printedRgb(int rgb, boolean pale) {
        double red = rgb >> 16 & 0xFF;
        double green = rgb >> 8 & 0xFF;
        double blue = rgb & 0xFF;
        if (pale) {
            red = 255 - (255 - red) * PALE;
            green = 255 - (255 - green) * PALE;
            blue = 255 - (255 - blue) * PALE;
        }
        double light = 0.299 * red + 0.587 * green + 0.114 * blue;
        double darker = light > LIGHTEST ? LIGHTEST / light : 1;
        return (int) (red * darker) << 16 | (int) (green * darker) << 8 | (int) (blue * darker);
    }
}
