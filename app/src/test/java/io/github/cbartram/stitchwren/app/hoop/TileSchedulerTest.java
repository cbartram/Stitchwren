// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class TileSchedulerTest {
    private static final int TILE = TileScheduler.TILE;
    private static final Bounds FIELD = new Bounds(-50, -50, 50, 50);
    private static final double SCALE = 10;
    /** Far from the hoop center, on a tile edge at this scale. */
    private static final double ACROSS = 78 * TileScheduler.TILE / SCALE;

    /** Hands each result back at once. */
    private final TileScheduler<BufferedImage> tiles =
            new TileScheduler<>(image -> image, Runnable::run, () -> { }, 0, TileScheduler.MAX_TILES);
    private final HoopContent content = content(-1);

    private static HoopContent content(int selected) {
        return new HoopContent(Plans.lines(0xFF0000, 0x0000FF), selected, FIELD, 0xF6F3EC);
    }

    /** A canvas of 2 x 2 tiles around the hoop center. */
    private TileScheduler.Picture<BufferedImage> show(HoopContent shown, double scale) {
        return tiles.update(shown, 0, 0, scale, 2 * TILE, 2 * TILE, false);
    }

    private int drawAll() {
        int drawn = 0;
        while (tiles.drawNext()) {
            drawn++;
        }
        return drawn;
    }

    @Test
    void visibleTilesComeFirstAndThenTheOnesAround() {
        show(content, SCALE);
        for (int i = 0; i < 4; i++) {
            tiles.drawNext();
        }

        assertThat(show(content, SCALE).complete()).isTrue();
        assertThat(drawAll()).isEqualTo(12);
        assertThat(tiles.tileCount()).isEqualTo(16);
    }

    @Test
    void theTileNearestToTheMiddleIsDrawnFirst() {
        tiles.update(content, 100, 0, 1, 3 * TILE, TILE, false);
        tiles.drawNext();

        TileScheduler.Picture<BufferedImage> picture = tiles.update(content, 100, 0, 1, 3 * TILE, TILE, false);

        assertThat(picture.tiles()).hasSize(1);
        TileScheduler.Placed<BufferedImage> first = picture.tiles().getFirst();
        assertThat(first.left()).isLessThanOrEqualTo(1.5 * TILE);
        assertThat(first.right()).isGreaterThanOrEqualTo(1.5 * TILE);
    }

    @Test
    void tilesFitTogetherWithoutGapsAlsoWhenStretched() {
        show(content, SCALE);
        drawAll();

        TileScheduler.Picture<BufferedImage> picture =
                tiles.update(content, 1.234, -0.567, SCALE * 1.137, 2 * TILE, 2 * TILE, true);

        for (TileScheduler.Placed<BufferedImage> tile : picture.tiles()) {
            assertThat(tile.left()).isEqualTo(Math.rint(tile.left()));
            assertThat(picture.tiles()).filteredOn(other -> other.top() == tile.top() && other != tile)
                    .allSatisfy(other -> assertThat(other.left() >= tile.right() || other.right() <= tile.left())
                            .isTrue());
        }
        assertThat(picture.tiles()).extracting(TileScheduler.Placed::right)
                .containsAnyElementsOf(picture.tiles().stream().map(TileScheduler.Placed::left).toList());
    }

    @Test
    void nothingIsDrawnWhileZooming() {
        show(content, SCALE);
        drawAll();

        TileScheduler.Picture<BufferedImage> picture =
                tiles.update(content, 0, 0, SCALE * 2, 2 * TILE, 2 * TILE, true);

        assertThat(picture.complete()).isTrue();
        assertThat(picture.sharp()).isFalse();
        assertThat(tiles.drawNext()).isFalse();
    }

    @Test
    @Timeout(5)
    void zoomingVeryFarOutCostsNoMoreThanTheTilesThereAre() {
        show(content, SCALE);
        drawAll();

        assertThat(tiles.update(content, 0, 0, SCALE / 1e6, 2 * TILE, 2 * TILE, true).complete()).isFalse();
    }

    @Test
    void waitingWorkThatTheViewLeftBehindIsSkipped() {
        show(content, SCALE);
        tiles.update(content, ACROSS, 0, SCALE, 2 * TILE, 2 * TILE, false);

        assertThat(drawAll()).isEqualTo(16);
        assertThat(tiles.update(content, ACROSS, 0, SCALE, 2 * TILE, 2 * TILE, false).complete()).isTrue();
    }

    @Test
    void tilesFarOutsideTheViewAreDropped() {
        show(content, SCALE);
        drawAll();
        for (int step = 1; step <= 20; step++) {
            tiles.update(content, step * TILE / SCALE, 0, SCALE, 2 * TILE, 2 * TILE, false);
            drawAll();
        }

        // Two visible tiles and two more on each side, in both directions.
        assertThat(tiles.tileCount()).isLessThanOrEqualTo(6 * 6);
    }

    @Test
    void theNumberOfTilesHasACap() {
        TileScheduler<BufferedImage> small =
                new TileScheduler<>(image -> image, Runnable::run, () -> { }, 0, 6);
        small.update(content, 0, 0, SCALE, 2 * TILE, 2 * TILE, false);
        while (small.drawNext()) {
            assertThat(small.tileCount()).isLessThanOrEqualTo(6);
        }

        small.update(content, 0, 0, SCALE * 2, 2 * TILE, 2 * TILE, false);
        while (small.drawNext()) {
            small.update(content, 0, 0, SCALE * 2, 2 * TILE, 2 * TILE, false);
            assertThat(small.tileCount()).isLessThanOrEqualTo(6);
        }

        assertThat(small.update(content, 0, 0, SCALE * 2, 2 * TILE, 2 * TILE, false).sharp()).isTrue();
    }

    @Test
    void aViewThatNeedsMoreThanTheCapStillGetsAllItsTiles() {
        TileScheduler<BufferedImage> small =
                new TileScheduler<>(image -> image, Runnable::run, () -> { }, 0, 1);
        small.update(content, 0, 0, SCALE, 2 * TILE, 2 * TILE, false);
        while (small.drawNext()) {
            small.update(content, 0, 0, SCALE, 2 * TILE, 2 * TILE, false);
        }

        assertThat(small.tileCount()).isEqualTo(4);
    }

    @Test
    void theOldPictureStaysAloneUntilNewContentIsComplete() {
        show(content, SCALE);
        drawAll();
        List<BufferedImage> old = images(show(content, SCALE));
        HoopContent highlighted = content(0);

        TileScheduler.Picture<BufferedImage> picture = show(highlighted, SCALE);
        for (int i = 0; i < 3; i++) {
            assertThat(picture.complete()).isFalse();
            assertThat(picture.outdated()).isFalse();
            assertThat(images(picture)).containsExactlyElementsOf(old);
            tiles.drawNext();
            picture = show(highlighted, SCALE);
        }
        tiles.drawNext();
        picture = show(highlighted, SCALE);
        assertThat(picture.complete()).isTrue();
        assertThat(images(picture)).hasSize(4).doesNotContainAnyElementsOf(old);
    }

    @Test
    void theOldPictureIsDroppedAsSoonAsItNoLongerCoversTheView() {
        show(content, SCALE);
        drawAll();
        List<BufferedImage> old = images(show(content, SCALE));
        HoopContent highlighted = content(0);
        show(highlighted, SCALE);
        tiles.drawNext();

        TileScheduler.Picture<BufferedImage> picture =
                tiles.update(highlighted, ACROSS, 0, SCALE, 2 * TILE, 2 * TILE, false);

        assertThat(picture.outdated()).isTrue();
        assertThat(images(picture)).doesNotContainAnyElementsOf(old);
    }

    @Test
    void aQuickSecondChangeKeepsTheLastWholePicture() {
        show(content, SCALE);
        drawAll();
        List<BufferedImage> old = show(content, SCALE).tiles().stream().map(TileScheduler.Placed::image).toList();
        show(content(0), SCALE);
        tiles.drawNext();

        TileScheduler.Picture<BufferedImage> picture = show(content(1), SCALE);

        assertThat(picture.tiles()).extracting(TileScheduler.Placed::image).containsExactlyElementsOf(old);
    }

    /** The share of a canvas under at least one tile, looked at every 8 pixels. */
    private static double covered(TileScheduler.Picture<BufferedImage> picture, int width, int height) {
        int under = 0;
        int places = 0;
        for (int y = 4; y < height; y += 8) {
            for (int x = 4; x < width; x += 8) {
                double atX = x;
                double atY = y;
                places++;
                under += picture.tiles().stream().anyMatch(tile -> tile.left() <= atX && atX < tile.right()
                        && tile.top() <= atY && atY < tile.bottom()) ? 1 : 0;
            }
        }
        return (double) under / places;
    }

    @Test
    void thePictureStaysWholeWhileTheScaleKeepsGrowing() {
        show(content, SCALE);
        drawAll();
        double scale = SCALE;
        for (int step = 0; step < 200; step++) {
            scale *= 1.01;
            assertThat(covered(show(content, scale), 2 * TILE, 2 * TILE)).isEqualTo(1);
            for (int i = 0; i < step % 4; i++) {
                tiles.drawNext();
                assertThat(covered(show(content, scale), 2 * TILE, 2 * TILE)).isEqualTo(1);
            }
        }
        drawAll();
        assertThat(show(content, scale).sharp()).isTrue();
    }

    @Test
    void thePictureDoesNotGoBlankWhileTheWindowChangesItsSize() {
        tiles.update(content, 0, 0, SCALE, 1600, 1000, false);
        drawAll();
        for (int step = 1; step <= 100; step++) {
            // At whole hoop, the scale follows the size of the window.
            double size = step <= 50 ? 1 + 0.01 * step : 1.5 - 0.01 * (step - 50);
            int width = (int) (1600 * size);
            int height = (int) (1000 * size);
            tiles.update(content, 0, 0, SCALE * size, width, height, false);
            tiles.drawNext();
            tiles.drawNext();
            assertThat(covered(tiles.update(content, 0, 0, SCALE * size, width, height, false), width, height))
                    .as("step %d", step).isGreaterThan(0.95);
        }
    }

    @Test
    void thePictureKeepsItsMiddleWhileZoomingOutStepByStep() {
        show(content, SCALE);
        drawAll();
        double scale = SCALE;
        for (int step = 0; step < 100; step++) {
            scale /= 1.01;
            show(content, scale);
            tiles.drawNext();
            // The old tiles shrink by the step, and new ones only take their place when they cover as much.
            assertThat(covered(show(content, scale), 2 * TILE, 2 * TILE)).isGreaterThan(0.45);
        }
        drawAll();
        assertThat(covered(show(content, scale), 2 * TILE, 2 * TILE)).isEqualTo(1);
    }

    @Test
    void aTileThatCannotBeDrawnIsNotWaitedFor() {
        List<PixelArea> asked = new ArrayList<>();
        TileScheduler<BufferedImage> failing = new TileScheduler<>((shown, area) -> {
            asked.add(area);
            if (area.left() == 0 && area.top() == 0) {
                // An error, which unlike an exception would end a thread.
                throw new StackOverflowError("test");
            }
            return PlanRenderer.render(shown.prepared(), area, shown.options());
        }, image -> image, Runnable::run, () -> { }, 0, TileScheduler.MAX_TILES);
        failing.update(content, 0, 0, SCALE, 2 * TILE, 2 * TILE, false);
        int errors = 0;
        boolean more = true;
        while (more) {
            try {
                more = failing.drawNext();
            } catch (StackOverflowError e) {
                errors++;
            }
        }

        TileScheduler.Picture<BufferedImage> picture =
                failing.update(content, 0, 0, SCALE, 2 * TILE, 2 * TILE, false);

        assertThat(errors).isEqualTo(1);
        assertThat(picture.complete()).isTrue();
        assertThat(picture.failed()).isTrue();
        assertThat(picture.tiles()).hasSize(3);
        assertThat(failing.drawNext()).isFalse();
    }

    private static List<BufferedImage> images(TileScheduler.Picture<BufferedImage> picture) {
        return picture.tiles().stream().map(TileScheduler.Placed::image).toList();
    }

    @Test
    void theOldScaleStaysBelowUntilTheNewOneIsSharp() {
        show(content, SCALE);
        drawAll();
        TileScheduler.Picture<BufferedImage> picture = show(content, SCALE * 2);

        assertThat(picture.tiles()).isNotEmpty();
        tiles.drawNext();
        picture = show(content, SCALE * 2);
        assertThat(picture.tiles().getLast().right() - picture.tiles().getLast().left()).isEqualTo(TILE);
        assertThat(picture.tiles().getFirst().right() - picture.tiles().getFirst().left()).isEqualTo(2 * TILE);
    }

    @Test
    void clearingKeepsNothingAndIgnoresWorkThatWasUnderWay() {
        Queue<Runnable> userInterface = new ArrayDeque<>();
        TileScheduler<BufferedImage> queued =
                new TileScheduler<>(image -> image, userInterface::add, () -> { }, 0, TileScheduler.MAX_TILES);
        queued.update(content, 0, 0, SCALE, 2 * TILE, 2 * TILE, false);
        queued.drawNext();

        queued.clear();
        userInterface.forEach(Runnable::run);

        assertThat(queued.tileCount()).isZero();
        assertThat(queued.drawNext()).isFalse();
    }

    @Test
    void theThreadsDrawAndStopWhenItIsClosed() throws InterruptedException {
        List<Thread> drawing = new ArrayList<>();
        CountDownLatch done = new CountDownLatch(16);
        TileScheduler<BufferedImage> threaded = new TileScheduler<>(image -> image, task -> {
            synchronized (drawing) {
                drawing.add(Thread.currentThread());
                task.run();
            }
            done.countDown();
        }, () -> { }, 2, TileScheduler.MAX_TILES);
        synchronized (drawing) {
            threaded.update(content, 0, 0, SCALE, 2 * TILE, 2 * TILE, false);
        }
        assertThat(done.await(20, TimeUnit.SECONDS)).isTrue();

        threaded.close();

        assertThat(drawing).allSatisfy(thread -> assertThat(thread.isAlive()).isFalse());
        assertThat(threaded.tileCount()).isZero();
    }
}
