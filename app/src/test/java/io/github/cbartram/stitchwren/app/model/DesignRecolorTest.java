// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.ThreadChart;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignRecolorTest {
    @TempDir
    Path folder;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final ThreadColor blue = preset(2);
    private final ThreadColor red = preset(5);
    private final ThreadColor yellow = preset(13);
    private Path file;

    private static ThreadColor preset(int number) {
        return PecPalette.threads().get(number - 1);
    }

    @BeforeEach
    void open() throws Exception {
        List<StitchBlock> blocks = List.of(block(red, 0), block(blue, 1), block(red, 2));
        file = Files.write(folder.resolve("rose.pes"),
                new PesCodec().write(new StitchPlan(blocks), new WriteOptions("rose")));
        designs.open(file);
    }

    private static StitchBlock block(ThreadColor thread, int x) {
        return new StitchBlock(thread, List.of(new Command.Jump(new Point(x, 0)), new Command.Stitch(new Point(x, 0)),
                new Command.Stitch(new Point(x, 2))));
    }

    private StitchPlan shown() {
        return designs.planProperty().get();
    }

    private StitchPlan read() {
        return designs.design().orElseThrow().plan();
    }

    private List<ThreadColor> threads() {
        return shown().blocks().stream().map(StitchBlock::thread).toList();
    }

    @Test
    void changesOneBlockOrAllWithItsThreadAndKeepsTheDesignAsRead() {
        StitchPlan first = shown();

        designs.recolorBlock(0, yellow);
        assertThat(threads()).containsExactly(yellow, blue, red);
        assertThat(designs.recoloredProperty().get()).isTrue();

        designs.resetColors();
        designs.recolorThread(2, yellow);
        assertThat(threads()).containsExactly(yellow, blue, yellow);
        assertThat(read()).isSameAs(first);
        assertThat(first.blocks()).extracting(StitchBlock::thread).containsExactly(red, blue, red);
    }

    @Test
    void resettingGivesTheFirstPlanBack() {
        StitchPlan first = shown();
        designs.recolorThread(0, yellow);
        designs.recolorBlock(1, red);

        designs.resetColors();

        assertThat(shown()).isSameAs(first);
        assertThat(designs.recoloredProperty().get()).isFalse();
    }

    @Test
    void openingAnotherDesignDropsTheChoices() {
        designs.recolorThread(0, yellow);

        designs.open(file);

        assertThat(shown()).isSameAs(read());
        assertThat(designs.recoloredProperty().get()).isFalse();
    }

    @Test
    void aBlockThatIsntThereChangesNothing() {
        StitchPlan first = shown();

        designs.recolorBlock(-1, yellow);
        designs.recolorThread(3, yellow);

        assertThat(shown()).isSameAs(first);
    }

    @Test
    void appliesASuggestionOnlyToThePlanItWasMadeFor() {
        ThreadChart chart = new ThreadChart("Chart", List.of(preset(20), preset(29)));
        ChartMatch match = ChartMatch.of(shown(), chart).orElseThrow();
        assertThat(shown()).isSameAs(read());

        designs.recolorBlock(0, yellow);
        designs.applyMatch(match);
        assertThat(threads()).containsExactly(yellow, blue, red);

        designs.resetColors();
        designs.applyMatch(ChartMatch.of(shown(), chart).orElseThrow());
        assertThat(threads()).allMatch(chart.threads()::contains);
        assertThat(threads().get(0)).isEqualTo(threads().get(2)).isNotEqualTo(threads().get(1));
    }

    @Test
    void aNewPlanKeepsTheSelectedBlockThatItStillHas() {
        designs.select(1);

        designs.recolorThread(1, yellow);
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(1);

        designs.showPlan(new StitchPlan(shown().blocks().subList(0, 2)));
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(1);
    }

    @Test
    void aNewPlanWithoutTheSelectedBlockClearsTheSelection() {
        designs.select(2);

        designs.showPlan(new StitchPlan(shown().blocks().subList(0, 2)));

        assertThat(designs.selectedBlockProperty().get()).isEqualTo(DesignViewModel.NO_BLOCK);
    }

    @Test
    void theSavedPesFileHasTheNewColors() throws Exception {
        designs.recolorThread(0, yellow);
        Path target = folder.resolve("new.pes");

        Files.write(target, new PesCodec().write(shown(), new WriteOptions("new")));

        assertThat(DesignFiles.read(target).plan().blocks()).extracting(StitchBlock::thread)
                .containsExactly(yellow, blue, yellow);
    }
}
