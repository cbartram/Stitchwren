// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Bounds;
import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class GoldenImageTest {
    private static final double CLOSE = 16;
    private static final int LINEN = 0xF7F5F0;
    private static final int DARK = 0x2B2B2D;
    private static final RenderOptions ON_LINEN = new RenderOptions(LINEN, Optional.empty(), true);

    @Test
    void satin() throws IOException {
        PreparedPlan plan = new Designs(Designs.RED).satin(-6, -2, 0, 12, 3)
                .trim().satin(-6, 2, 0.35, 5, 1.5)
                .trim().satin(3, 1.2, 1.2, 3.5, 4)
                .prepare();

        GoldenImages.assertMatches("satin", PlanRenderer.render(plan, area(CLOSE), ON_LINEN));
    }

    @Test
    void fill() throws IOException {
        PreparedPlan plan = new Designs(Designs.BLUE).fill(-6.5, -4, 13, 8).prepare();

        GoldenImages.assertMatches("fill", PlanRenderer.render(plan, area(CLOSE), ON_LINEN));
    }

    @Test
    void trimsAndJumps() throws IOException {
        // Loose thread joins the first two satins and the two lines. The third satin and the lines start after a trim.
        PreparedPlan plan = new Designs(Designs.RED)
                .satin(-6, -3, 0, 3, 2).jump(-2, -3).satin(-2, -3, 0, 3, 2)
                .trim().jump(4, -3).satin(4, -3, 0, 3, 2)
                .trim().jump(-6, 2).run(-6, 2, -3.5, 3, -1, 2).jump(1, 3.5).run(1, 3.5, 3.5, 2.5, 6, 3.5)
                .prepare();

        GoldenImages.assertMatches("trims-and-jumps", PlanRenderer.render(plan, area(CLOSE), ON_LINEN));
    }

    @Test
    void darkBackground() throws IOException {
        PreparedPlan plan = new Designs(Designs.WHITE).satin(-6, -3, 0, 5, 2.5)
                .change(Designs.BLACK).satin(1, -3, 0, 5, 2.5)
                .change(Designs.BLUE).fill(-6, 0, 5, 4)
                .change(Designs.RED).run(1, 1, 3.5, 2, 6, 1).jump(6, 3).run(6, 3, 3.5, 4, 1, 3)
                .prepare();
        RenderOptions options = new RenderOptions(DARK, Optional.of(new Bounds(-6.8, -4.8, 6.8, 4.8)), true);

        GoldenImages.assertMatches("dark-background", PlanRenderer.render(plan, area(CLOSE), options));
    }

    @Test
    void simpleWhenZoomedOut() throws IOException {
        RenderOptions options = new RenderOptions(LINEN, Optional.of(new Bounds(-15, -12, 15, 12)), true);

        GoldenImages.assertMatches("simple", PlanRenderer.render(PreparedPlan.of(Designs.mixed()),
                PixelArea.covering(new Bounds(-16, -13, 16, 13), 5), options));
    }

    private static PixelArea area(double pixelsPerMm) {
        return PixelArea.covering(new Bounds(-7.5, -5.5, 7.5, 5.5), pixelsPerMm);
    }
}
