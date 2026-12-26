// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class HoopContentTest {
    private static final Bounds FIELD = new Bounds(-50, -50, 50, 50);
    private static final int FABRIC = 0xF6F3EC;
    private final StitchPlan plan = Plans.lines(0xFF0000, 0x00AA00, 0x0000FF);

    @Test
    void theSelectedBlockIsDrawnLastAndTheOthersFade() {
        StitchPlan shown = new HoopContent(plan, 0, FIELD, FABRIC).shown();

        assertThat(shown.blocks().getLast()).isEqualTo(plan.blocks().getFirst());
        assertThat(shown.blocks()).extracting(StitchBlock::commands).containsExactly(plan.blocks().get(1).commands(),
                plan.blocks().get(2).commands(), plan.blocks().get(0).commands());
        assertThat(shown.blocks().get(0).thread().rgb()).isEqualTo(0xB9E1B1);
    }

    @Test
    void withoutASelectionThePlanIsDrawnAsItIs() {
        assertThat(new HoopContent(plan, -1, FIELD, FABRIC).shown()).isSameAs(plan);
        assertThat(new HoopContent(plan, 3, FIELD, FABRIC).shown()).isSameAs(plan);
    }

    @Test
    void theFabricGetsDarkerBehindAPaleThread() {
        StitchPlan pale = Plans.lines(0xFFFFFF, 0x000000);

        assertThat(new HoopContent(pale, 0, FIELD, FABRIC).fabric()).isNotEqualTo(FABRIC);
        assertThat(new HoopContent(pale, 1, FIELD, FABRIC).fabric()).isEqualTo(FABRIC);
        assertThat(new HoopContent(pale, -1, FIELD, FABRIC).fabric()).isEqualTo(FABRIC);
    }

    @Test
    void theFabricOnlyGetsDarkerWhenThatShowsTheThreadBetter() {
        // On the dark fabric, this gray stands out more than it would on the darker one.
        assertThat(new HoopContent(Plans.lines(0xA6A6A6), 0, FIELD, 0xCFCCC4).fabric()).isEqualTo(0xCFCCC4);
    }

    @Test
    void aBlockAmongSixtyShowsWhereAllTheLaterOnesCoverIt() {
        int[] colors = new int[60];
        Arrays.fill(colors, 0x0000FF);
        colors[29] = 0xFF0000;
        List<StitchBlock> blocks = new ArrayList<>();
        for (StitchBlock block : Plans.lines(colors).blocks()) {
            // All on top of each other, along the middle.
            blocks.add(new StitchBlock(block.thread(), List.of(new Command.Stitch(new Point(-20, 0)),
                    new Command.Stitch(new Point(20, 0)))));
        }
        HoopContent content = new HoopContent(new StitchPlan(blocks), 29, FIELD, FABRIC);

        BufferedImage picture = PlanRenderer.render(content.prepared(), new PixelArea(-20, -20, 40, 40, 4),
                content.options());

        int middle = picture.getRGB(30, 20);
        assertThat(middle >> 16 & 0xFF).isGreaterThan(200);
        assertThat(middle & 0xFF).isLessThan(60);
    }
}
