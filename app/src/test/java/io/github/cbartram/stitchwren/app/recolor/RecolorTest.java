// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import static io.github.cbartram.stitchwren.app.recolor.TestPlans.plan;
import static io.github.cbartram.stitchwren.app.recolor.TestPlans.thread;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RecolorTest {
    private final ThreadColor red = thread(0xFF0000, "1");
    private final ThreadColor blue = thread(0x0000FF, "2");
    private final ThreadColor green = thread(0x00FF00, "3");
    private final StitchPlan original = plan(red, blue, red, red);

    @Test
    void changesOnlyTheThreadOfTheChosenBlocks() {
        StitchPlan changed = Recolor.NONE.with(original, List.of(2), green).apply(original);

        assertThat(changed.blocks()).extracting(StitchBlock::thread).containsExactly(red, blue, green, red);
        assertThat(changed.blocks()).extracting(StitchBlock::commands)
                .containsExactlyElementsOf(original.blocks().stream().map(StitchBlock::commands).toList());
    }

    @Test
    void neverJoinsBlocksThatGetTheSameThread() {
        StitchPlan changed = Recolor.NONE.with(original, List.of(1), red).apply(original);

        assertThat(changed.blocks()).hasSize(4);
    }

    @Test
    void givingTheFirstThreadsBackGivesTheVeryFirstPlan() {
        Recolor changed = Recolor.NONE.with(original, List.of(0, 1), green);

        Recolor back = changed.with(original, List.of(0), red).with(original, List.of(1), blue);

        assertThat(back).isEqualTo(Recolor.NONE);
        assertThat(back.apply(original)).isSameAs(original);
    }

    @Test
    void findsTheBlocksWithTheSameThread() {
        assertThat(Recolor.sameThread(original, 2)).containsExactly(0, 2, 3);
    }

    @Test
    void swapsThreadsAllAtOnce() {
        Recolor swapped = Recolor.NONE.swapped(original, Map.of(red, blue, blue, red));

        assertThat(swapped.apply(original).blocks()).extracting(StitchBlock::thread)
                .containsExactly(blue, red, blue, blue);
    }

    @Test
    void anotherBrandIsAnotherThread() {
        ThreadColor otherRed = new ThreadColor(0xFF0000, "Thread 1", "Other", "1");

        assertThat(Recolor.sameThread(plan(red, otherRed), 0)).containsExactly(0);
    }
}
