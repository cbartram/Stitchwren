// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.awt.image.BufferedImage;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HoopModelTest {
    private static final Bounds FIELD = new Bounds(-50, -50, 50, 50);
    private static final int FABRIC = 0xF6F3EC;

    private final List<WeakReference<BufferedImage>> images = new ArrayList<>();
    private final TileScheduler<BufferedImage> tiles = new TileScheduler<>(image -> {
        images.add(new WeakReference<>(image));
        return image;
    }, Runnable::run, () -> { }, 0, TileScheduler.MAX_TILES);
    private final HoopModel<BufferedImage> model = new HoopModel<>(tiles);
    private final StitchPlan plan = Plans.lines(0xFF0000, 0x0000FF);
    private final Object design = new Object();

    private void open(Object shownDesign, StitchPlan shownPlan) {
        model.show(shownDesign, shownPlan, -1, FIELD, FABRIC);
    }

    private void draw() {
        model.picture(1, false);
        while (tiles.drawNext()) {
            // Each tile arrives at once.
        }
        model.picture(1, false);
    }

    @Test
    void aNewDesignShowsTheWholeHoop() {
        model.resize(800, 600);
        open(design, plan);
        model.zoom(3, 100, 100);
        model.pan(40, 40);

        open(new Object(), Plans.lines(0x00FF00));

        assertThat(model.view()).isEqualTo(HoopView.fit(800, 600, FIELD));
    }

    @Test
    void anotherPlanOfTheSameDesignKeepsTheViewAndTheOldPicture() {
        model.resize(800, 600);
        open(design, plan);
        draw();
        model.zoom(3, 100, 100);
        draw();
        HoopView view = model.view();
        StitchPlan recolored = Plans.lines(0x00FF00, 0x0000FF);

        open(design, recolored);

        assertThat(model.view()).isEqualTo(view);
        assertThat(model.drawnPlan()).isSameAs(plan);
        assertThat(model.picture(1, false).tiles()).isNotEmpty();
        draw();
        assertThat(model.drawnPlan()).isSameAs(recolored);
    }

    @Test
    void thePlanCountsAsDrawnOnlyWhenAllVisibleTilesAreThere() {
        model.resize(800, 600);
        open(design, plan);
        model.picture(1, false);
        assertThat(model.drawnPlan()).isNull();
        tiles.drawNext();
        model.picture(1, false);
        assertThat(model.drawnPlan()).isNull();

        draw();
        assertThat(model.drawnPlan()).isSameAs(plan);

        open(new Object(), Plans.lines(0x00FF00));
        assertThat(model.drawnPlan()).isNull();
    }

    @Test
    void theHoopStaysWholeWhileTheWindowChangesUntilSomeoneMovesIt() {
        open(design, plan);
        assertThat(model.picture(1, false)).isNull();
        model.resize(800, 600);
        model.resize(1000, 900);
        assertThat(model.view()).isEqualTo(HoopView.fit(1000, 900, FIELD));

        model.pan(10, 0);
        HoopView moved = model.view();
        model.resize(500, 500);
        assertThat(model.view()).isEqualTo(moved);

        model.showWholeHoop();
        assertThat(model.view()).isEqualTo(HoopView.fit(500, 500, FIELD));
    }

    @Test
    void realSizeKeepsTheMiddle() {
        model.resize(800, 600);
        open(design, plan);
        model.pan(30, 30);
        HoopView before = model.view();

        model.showRealSize(127);

        assertThat(model.view().scale()).isCloseTo(5, within(1e-9));
        assertThat(model.view().centerX()).isEqualTo(before.centerX());
        assertThat(model.view().centerY()).isEqualTo(before.centerY());
    }

    private StitchPlan moved(double x, double y, int stitches) {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < stitches; i++) {
            commands.add(new Command.Stitch(new Point(x + i, y)));
        }
        return new StitchPlan(List.of(new StitchBlock(Plans.thread(0xFF0000), commands)));
    }

    @Test
    void aDesignFarOutsideTheHoopIsDrawnAndCanBeReached() {
        model.resize(800, 600);
        StitchPlan far = moved(100_000, -100_000, 10);
        open(design, far);
        draw();

        assertThat(model.drawnPlan()).isSameAs(far);
        assertThat(model.view().scale()).isPositive().isLessThan(HoopView.MIN_SCALE);
        assertThat(model.view().at(400, -300).x()).isGreaterThanOrEqualTo(100_009);
        assertThat(model.view().at(-400, 300).y()).isGreaterThanOrEqualTo(50);

        // Zooming in on where the design is, at the upper right.
        HoopView view = model.view();
        double x = (100_004 - view.centerX()) * view.scale();
        double y = (-100_000 - view.centerY()) * view.scale();
        model.zoom(1e9, x, y);
        draw();

        assertThat(model.view().scale()).isEqualTo(HoopView.MAX_SCALE);
        assertThat(model.view().at(x, y).x()).isCloseTo(100_004, within(1.0));
        assertThat(model.drawnPlan()).isSameAs(far);
        assertThat(tiles.tileCount()).isLessThanOrEqualTo(TileScheduler.MAX_TILES);
    }

    @Test
    void aSingleStitchIsDrawnWithoutTrouble() {
        model.resize(800, 600);
        StitchPlan single = moved(5, 5, 1);
        open(design, single);
        draw();
        model.show(design, single, 0, FIELD, FABRIC);
        draw();

        assertThat(model.drawnPlan()).isSameAs(single);
        assertThat(model.view()).isEqualTo(HoopView.fit(800, 600, FIELD));
        assertThat(model.picture(1, false).failed()).isFalse();
    }

    @Test
    void openingFiftyDesignsDoesNotKeepTheirMemory(@TempDir Path folder) throws Exception {
        List<WeakReference<StitchPlan>> plans = new ArrayList<>();
        DesignViewModel designs = new DesignViewModel(file -> {
            StitchPlan read = Plans.lines(0xFF0000, 0x0000FF);
            plans.add(new WeakReference<>(read));
            return new DecodedDesign(read, "test", List.of());
        }, Runnable::run, Runnable::run);
        designs.planProperty().addListener(_ -> model.show(designs.design().orElse(null), designs.planProperty().get(),
                designs.selectedBlockProperty().get(), FIELD, FABRIC));
        model.resize(800, 600);
        Path file = Files.write(folder.resolve("design.pes"), new byte[1]);

        for (int i = 0; i < 50; i++) {
            designs.open(file);
            draw();
            designs.select(0);
            model.show(designs.design().orElse(null), designs.planProperty().get(), 0, FIELD, FABRIC);
            draw();
            model.zoom(2, 0, 0);
            draw();
        }
        int keptNow = tiles.tileCount();
        for (int attempt = 0; attempt < 50 && (alive(plans) > 1 || alive(images) > keptNow); attempt++) {
            System.gc();
            Thread.sleep(10);
        }

        assertThat(plans).hasSize(50);
        assertThat(alive(plans)).isEqualTo(1);
        assertThat(images.size()).isGreaterThan(20 * keptNow);
        assertThat(alive(images)).isLessThanOrEqualTo(keptNow);
    }

    private static <T> long alive(List<WeakReference<T>> references) {
        return references.stream().filter(reference -> reference.get() != null).count();
    }
}
