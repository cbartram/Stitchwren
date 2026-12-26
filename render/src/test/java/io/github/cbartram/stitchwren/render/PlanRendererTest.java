// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PlanRendererTest {
    private static final int WHITE = 0xFFFFFF;
    private static final int RED = 0xED171F;
    private static final RenderOptions OPTIONS =
            new RenderOptions(new Bounds(-10, -10, 10, 10), 10, WHITE, Optional.empty(), true);

    @Test
    void drawsStitchesInTheThreadColorWithYPointingDown() {
        BufferedImage image = PlanRenderer.render(plan(stitch(-5, 5), stitch(5, 5)), OPTIONS);

        assertThat(image.getWidth()).isEqualTo(200);
        assertThat(rgb(image, 0, 5)).isEqualTo(RED);
        assertThat(rgb(image, 0, -5)).isEqualTo(WHITE);
    }

    @Test
    void leavesTrimmedGapsEmpty() {
        Command jump = new Command.Jump(new Point(5, 0));
        BufferedImage trimmed = PlanRenderer.render(
                plan(stitch(-6, 0), stitch(-5, 0), new Command.Trim(), jump, stitch(5, 0), stitch(6, 0)), OPTIONS);
        BufferedImage carried = PlanRenderer.render(
                plan(stitch(-6, 0), stitch(-5, 0), jump, stitch(5, 0), stitch(6, 0)), OPTIONS);

        assertThat(inkBetween(trimmed, -4, 4)).isZero();
        assertThat(inkBetween(carried, -4, 4)).isPositive();
    }

    private static int inkBetween(BufferedImage image, double fromX, double toX) {
        int ink = 0;
        for (double x = fromX; x < toX; x += 0.1) {
            ink += rgb(image, x, 0) == WHITE ? 0 : 1;
        }
        return ink;
    }

    private static int rgb(BufferedImage image, double x, double y) {
        return image.getRGB((int) ((x + 10) * 10), (int) ((y + 10) * 10)) & 0xFFFFFF;
    }

    private static Command stitch(double x, double y) {
        return new Command.Stitch(new Point(x, y));
    }

    private static StitchPlan plan(Command... commands) {
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(RED, "Red", "", ""), List.of(commands))));
    }
}
