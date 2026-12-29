// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThreadOrderViewModelTest {
    @TempDir
    private Path folder;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final ThreadOrderViewModel order = new ThreadOrderViewModel(designs, Runnable::run, Runnable::run);
    private final ThreadColor red = PecPalette.threads().get(4);
    private final ThreadColor blue = PecPalette.threads().get(1);

    @Test
    void saysWhatTheOrderSavesAndLeavesItOffForAnOpenedDesign() throws Exception {
        open(red, blue, red);

        assertThat(order.onProperty().get()).isFalse();
        assertThat(order.savingsProperty().get()).isEqualTo("Would save 1 of 2 thread changes");
        assertThat(designs.planProperty().get().blocks()).hasSize(3);
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void switchesTheOrderAndBack() throws Exception {
        open(red, blue, red);
        StitchPlan read = designs.planProperty().get();

        order.set(true);

        assertThat(order.onProperty().get()).isTrue();
        assertThat(order.savingsProperty().get()).isEqualTo("Saves 1 of 2 thread changes");
        assertThat(designs.planProperty().get().blocks()).extracting(StitchBlock::thread).containsExactly(red, blue);
        assertThat(designs.unsavedChanges().orElseThrow().changes())
                .containsExactly("Sewing with fewer thread changes");

        order.set(false);

        assertThat(designs.planProperty().get()).isSameAs(read);
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void keepsThePickedPartPickedInTheNewOrder() throws Exception {
        open(red, blue, red);
        designs.select(1);

        order.set(true);

        assertThat(designs.selectedBlockProperty().get()).isEqualTo(1);
        designs.select(0);
        designs.recolorBlock(0, blue);
        assertThat(designs.planProperty().get().blocks()).extracting(StitchBlock::thread).containsExactly(blue);
    }

    @Test
    void picksTheSamePartAgainWhenItWasJoinedToAnother() throws Exception {
        open(red, blue, red);
        designs.select(2);

        order.set(true);
        assertThat(designs.selectedBlockProperty().get()).isZero();
        order.set(false);

        assertThat(designs.selectedBlockProperty().get()).isEqualTo(2);
        order.set(true);
        designs.select(1);
        designs.select(0);
        order.set(false);
        assertThat(designs.selectedBlockProperty().get()).isZero();
    }

    @Test
    void saysNothingWhenNothingIsSaved() throws Exception {
        open(red, blue);

        assertThat(order.savingsProperty().get()).isEmpty();
    }

    @Test
    void showsASwitchThatIsOnAlsoWhenItSavesNothing() throws Exception {
        open(red, blue);

        order.set(true);

        assertThat(order.onProperty().get()).isTrue();
        assertThat(order.savingsProperty().get()).isEqualTo("Saves no thread changes right now");
        order.set(false);
        assertThat(order.savingsProperty().get()).isEmpty();
    }

    @Test
    void saysThatStopsAreKeptOnlyWhenThereAreSome() throws Exception {
        open(red, blue, red);
        assertThat(order.keepsStopsProperty().get()).isFalse();

        open(red, red, blue);
        assertThat(order.keepsStopsProperty().get()).isTrue();
    }

    @Test
    void followsTheThreadsThatThePersonChose() throws Exception {
        open(red, blue, red);

        designs.recolorBlock(1, red);

        assertThat(order.savingsProperty().get()).isEqualTo("Would save 2 of 2 thread changes");
    }

    /** A large design is compared in the background, and the sign for that is the one of every large change. */
    @Test
    void sewsALargeDesignInItsNewOrderInTheBackground() throws Exception {
        List<Runnable> waiting = new ArrayList<>();
        DesignViewModel later = new DesignViewModel(DesignFiles::read, waiting::add, Runnable::run);
        StitchPlan plan = new StitchPlan(List.of(sewn(red, 0, DesignViewModel.QUICK_STITCHES), sewn(blue, 20, 2),
                sewn(red, 40, 2)));
        later.open(write(plan));
        waiting.removeFirst().run();

        later.setFewerThreadChanges(true);

        assertThat(later.workingProperty().get()).isTrue();
        assertThat(later.planIsCurrent()).isFalse();
        waiting.removeFirst().run();
        assertThat(later.workingProperty().get()).isFalse();
        assertThat(later.planProperty().get().blocks()).hasSize(2);
    }

    /** Comparing many parts can take seconds, also when they have few stitches. */
    @Test
    void findsTheOrderOfManyPartsInTheBackground() throws Exception {
        List<Runnable> waiting = new ArrayList<>();
        DesignViewModel later = new DesignViewModel(DesignFiles::read, waiting::add, Runnable::run);
        List<StitchBlock> parts = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            parts.add(sewn(i % 2 == 0 ? red : blue, 10 * i, 2));
        }
        later.open(write(new StitchPlan(parts)));
        waiting.removeFirst().run();

        later.setFewerThreadChanges(true);

        assertThat(later.workingProperty().get()).isTrue();
        waiting.removeFirst().run();
        assertThat(later.planProperty().get().blocks()).hasSize(2);
    }

    private void open(ThreadColor... threads) throws Exception {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < threads.length; i++) {
            blocks.add(sewn(threads[i], 10 * i, 2));
        }
        designs.open(write(new StitchPlan(blocks)));
    }

    private Path write(StitchPlan plan) throws Exception {
        return Files.write(folder.resolve("parts.pes"), new PesCodec().write(plan, new WriteOptions("parts")));
    }

    /** A part far from the others, so that it can be sewn in any order. */
    private static StitchBlock sewn(ThreadColor thread, double x, int stitches) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(x, 0)));
        for (int i = 0; i < stitches; i++) {
            commands.add(new Command.Stitch(new Point(x + i % 2, 0)));
        }
        return new StitchBlock(thread, commands);
    }
}
