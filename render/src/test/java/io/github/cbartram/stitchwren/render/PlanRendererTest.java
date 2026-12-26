// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Bounds;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PlanRendererTest {
    private static final int GREEN = 0x00FF00;
    private static final double SIMPLE = 5;
    private static final double SHADED = 20;
    private static final RenderOptions OPTIONS = new RenderOptions(Designs.WHITE, Optional.empty(), true);

    @ParameterizedTest
    @ValueSource(doubles = {SIMPLE, SHADED})
    void yPointsDown(double scale) {
        BufferedImage image = draw(new Designs(Designs.RED).run(-5, 5, 5, 5).prepare(), scale);

        assertThat(rgb(image, scale, 0, 5)).isNotEqualTo(Designs.WHITE);
        assertThat(rgb(image, scale, 0, -5)).isEqualTo(Designs.WHITE);
    }

    @Test
    void leavesTrimmedGapsEmptyAndDrawsLooseThread() {
        PreparedPlan trimmed = new Designs(Designs.RED).run(-6, 0, -5, 0).trim().jump(5, 0).run(5, 0, 6, 0).prepare();
        PreparedPlan carried = new Designs(Designs.RED).run(-6, 0, -5, 0).jump(5, 0).run(5, 0, 6, 0).prepare();
        RenderOptions hidden = new RenderOptions(Designs.WHITE, Optional.empty(), false);

        assertThat(ink(draw(trimmed, SHADED), -4, 4, SHADED)).isZero();
        assertThat(ink(draw(carried, SHADED), -4, 4, SHADED)).isPositive();
        assertThat(ink(PlanRenderer.render(carried, whole(SHADED), hidden), -4, 4, SHADED)).isZero();
    }

    /** Covers flat and shaded threads, and scales where nothing falls on whole pixels. */
    @ParameterizedTest
    @ValueSource(doubles = {1.28, 3.7795, SIMPLE, 7.3, 12.5, 41.7})
    void neighboringTilesEqualOneLargeImage(double scale) {
        PreparedPlan plan = PreparedPlan.of(Designs.mixed());
        RenderOptions options = new RenderOptions(0x2B2B2D, Optional.of(new Bounds(-9.5, -9.5, 9.5, 9.5)), true);
        int tile = 300;
        BufferedImage large = PlanRenderer.render(plan, new PixelArea(-tile, -tile, 2 * tile, 2 * tile, scale),
                options);

        BufferedImage joined = new BufferedImage(2 * tile, 2 * tile, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 2; y++) {
            for (int x = 0; x < 2; x++) {
                BufferedImage part = PlanRenderer.render(plan,
                        new PixelArea((x - 1) * tile, (y - 1) * tile, tile, tile, scale), options);
                joined.setRGB(x * tile, y * tile, tile, tile, pixels(part), 0, tile);
            }
        }

        assertThat(pixels(joined)).isEqualTo(pixels(large));
    }

    @Test
    void severalThreadsDrawTheSamePixels() throws Exception {
        PreparedPlan plan = PreparedPlan.of(Designs.mixed());
        PixelArea tile = new PixelArea(-256, -256, 512, 512, SHADED);
        int[] expected = pixels(PlanRenderer.render(plan, tile, OPTIONS));
        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);

        try (var workers = Executors.newFixedThreadPool(threads)) {
            List<Future<int[]>> pictures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                pictures.add(workers.submit(() -> {
                    ready.countDown();
                    ready.await();
                    return pixels(PlanRenderer.render(plan, tile, OPTIONS));
                }));
            }
            for (Future<int[]> picture : pictures) {
                assertThat(picture.get()).isEqualTo(expected);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(doubles = {96 / 25.4, 218 / 25.4})
    void tenMillimetersAreTenMillimetersOnTheScreen(double pixelsPerMm) {
        BufferedImage image = draw(new Designs(Designs.BLACK).run(-5, 0, 5, 0).prepare(), pixelsPerMm);

        // The thread is round at both ends and reaches half its width past the needle holes.
        assertThat(ink(image, -9, 9, pixelsPerMm) / pixelsPerMm)
                .isCloseTo(10 + PlanRenderer.THREAD_WIDTH_MM, within(1 / pixelsPerMm));
    }

    @ParameterizedTest
    @ValueSource(doubles = {1, 2.3, SIMPLE})
    void thinThreadsKeepTheirWidth(double scale) {
        BufferedImage image = draw(new Designs(Designs.BLACK).run(-9, 0.1, 0, 0.1, 9, 0.1).prepare(), scale);

        double dark = 0;
        int column = image.getWidth() / 4;
        for (int y = 0; y < image.getHeight(); y++) {
            dark += 1 - (image.getRGB(column, y) & 0xFF) / 255.0;
        }

        assertThat(dark / scale).isCloseTo(PlanRenderer.THREAD_WIDTH_MM, within(0.02));
    }

    @ParameterizedTest
    @CsvSource({"5, 0.1", "5, 0.5", "5, 2.5", "6, 0.1", "6, 0.3", "2.3, 0.1", "1, 0.1"})
    void shortStitchesDoNotMakeALineWider(double scale, double stitch) {
        double radius = 7;
        int stitches = (int) Math.round(2 * Math.PI * radius / stitch);
        double[] circle = new double[2 * stitches + 2];
        for (int i = 0; i <= stitches; i++) {
            circle[2 * i] = radius * Math.cos(2 * Math.PI * i / stitches);
            circle[2 * i + 1] = radius * Math.sin(2 * Math.PI * i / stitches);
        }

        double area = blackArea(draw(new Designs(Designs.BLACK).run(circle).prepare(), scale), scale);

        double expected = 2 * Math.PI * radius * PlanRenderer.THREAD_WIDTH_MM;
        assertThat(area / expected).isCloseTo(1, within(0.02));
    }

    /** Any gap or overlap where stitches meet would change the area. */
    @ParameterizedTest
    @ValueSource(doubles = {0.1, 0.5, 1.1})
    void aStraightLineHasNoGapsBetweenStitches(double stitch) {
        double[] line = new double[2 * (int) Math.round(18 / stitch) + 2];
        for (int i = 0; i < line.length; i += 2) {
            line[i] = -9 + i / 2 * stitch;
        }
        BufferedImage image = draw(new Designs(Designs.BLACK).run(line).prepare(), SIMPLE);
        BufferedImage single = draw(new Designs(Designs.BLACK).run(-9, 0, 9, 0).prepare(), SIMPLE);

        for (int x = column(-8, SIMPLE); x < column(8, SIMPLE); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                assertThat(GoldenImages.difference(image.getRGB(x, y), single.getRGB(x, y))).isLessThanOrEqualTo(2);
            }
        }
    }

    @Test
    void turnsAreRoundOnTheOutside() {
        BufferedImage image = draw(new Designs(Designs.BLACK).run(-5, 0, 0, 0, 0, -5).prepare(), 6);

        assertThat(rgb(image, 6, 0.05, 0.05) & 0xFF).isLessThan(60);
    }

    @ParameterizedTest
    @ValueSource(doubles = {1, 3.3, SIMPLE, 7.7, 13.1})
    void fabricDoesNotShineThroughAFill(double scale) {
        PreparedPlan plan = new Designs(Designs.BLACK).fill(-9, -9, 18, 18).prepare();
        BufferedImage image = PlanRenderer.render(plan, whole(scale),
                new RenderOptions(GREEN, Optional.empty(), true));

        int brightest = 0;
        for (double y = -8; y < 8; y += 0.5 / scale) {
            for (double x = -8; x < 8; x += 0.5 / scale) {
                int rgb = rgb(image, scale, x, y);
                brightest = Math.max(brightest, (rgb >> 8 & 0xFF) - (rgb >> 16 & 0xFF));
            }
        }

        assertThat(brightest).isLessThanOrEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {Designs.RED, Designs.BLUE, Designs.WHITE, 0x808080, 0xFEBA35})
    void shadingKeepsTheColorOfTheThread(int color) {
        PreparedPlan fill = new Designs(color).fill(-9, -9, 18, 18).prepare();
        PreparedPlan satin = new Designs(color).satin(-9, 0, 0, 18, 18).prepare();

        assertThat(GoldenImages.difference(averageColor(draw(fill, SHADED)), color)).isLessThan(25);
        assertThat(GoldenImages.difference(averageColor(draw(satin, SHADED)), color)).isLessThan(35);
    }

    @Test
    void threadIsShadedOnlyWhenItIsWideEnough() {
        double limit = PlanRenderer.SHADED_FROM_PX / PlanRenderer.THREAD_WIDTH_MM;
        PreparedPlan plan = new Designs(Designs.BLUE).fill(-9, -9, 18, 18).prepare();

        assertThat(contrast(draw(plan, limit * 0.99), Designs.BLUE)).isLessThanOrEqualTo(2);
        assertThat(contrast(draw(plan, limit), Designs.BLUE)).isGreaterThan(30);
    }

    @Test
    void lockStitchesInPlaceAreDots() {
        BufferedImage image = draw(new Designs(Designs.RED).run(0, 0, 0, 0).prepare(), SHADED);

        assertThat(rgb(image, SHADED, 0, 0)).isNotEqualTo(Designs.WHITE);
        assertThat(ink(image, -9, 9, SHADED) / SHADED).isCloseTo(PlanRenderer.THREAD_WIDTH_MM, within(0.1));
    }

    @Test
    void drawsTheFieldBelowTheThread() {
        RenderOptions options = new RenderOptions(Designs.WHITE, Optional.of(new Bounds(-5, -5, 5, 5)), true);
        PreparedPlan plan = new Designs(Designs.RED).run(-5, -2, -5, 2).prepare();
        BufferedImage image = PlanRenderer.render(plan, whole(SIMPLE), options);

        assertThat(rgb(image, SIMPLE, -5, 4)).isEqualTo(0x9A9A9A);
        assertThat(rgb(image, SIMPLE, -5, 1)).isEqualTo(Designs.RED);
        assertThat(rgb(image, SIMPLE, 0, 0)).isEqualTo(0x9A9A9A);
        assertThat(rgb(image, SIMPLE, 7, 0)).isEqualTo(Designs.WHITE);
    }

    @Test
    void anEmptyPlanLeavesOnlyFabric() {
        BufferedImage image = draw(new Designs(Designs.RED).prepare(), SHADED);

        assertThat(pixels(image)).containsOnly(0xFF000000 | Designs.WHITE);
        assertThat(GraphicsEnvironment.isHeadless()).isTrue();
    }

    private static PixelArea whole(double scale) {
        return PixelArea.covering(new Bounds(-10, -10, 10, 10), scale);
    }

    private static BufferedImage draw(PreparedPlan plan, double scale) {
        return PlanRenderer.render(plan, whole(scale), OPTIONS);
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    /** The number of pixel columns between two positions that aren't all white. */
    private static int ink(BufferedImage image, double fromX, double toX, double scale) {
        int columns = 0;
        for (int x = column(fromX, scale); x < column(toX, scale); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                if ((image.getRGB(x, y) & 0xFFFFFF) != Designs.WHITE) {
                    columns++;
                    break;
                }
            }
        }
        return columns;
    }

    /** How many square millimeters are black, counting gray pixels in part. */
    private static double blackArea(BufferedImage image, double scale) {
        return Arrays.stream(pixels(image)).mapToDouble(rgb -> 1 - (rgb & 0xFF) / 255.0).sum() / scale / scale;
    }

    private static int averageColor(BufferedImage image) {
        long red = 0;
        long green = 0;
        long blue = 0;
        int[] middle = middle(image);
        for (int rgb : middle) {
            red += rgb >> 16 & 0xFF;
            green += rgb >> 8 & 0xFF;
            blue += rgb & 0xFF;
        }
        return (int) (red / middle.length) << 16 | (int) (green / middle.length) << 8 | (int) (blue / middle.length);
    }

    /** How far the middle of a picture gets from a color. */
    private static int contrast(BufferedImage image, int color) {
        return Arrays.stream(middle(image)).map(rgb -> GoldenImages.difference(rgb, color)).max().orElseThrow();
    }

    private static int[] middle(BufferedImage image) {
        int width = image.getWidth() / 2;
        int height = image.getHeight() / 2;
        return image.getRGB(width / 2, height / 2, width, height, null, 0, width);
    }

    private static int rgb(BufferedImage image, double scale, double x, double y) {
        return image.getRGB(column(x, scale), column(y, scale)) & 0xFFFFFF;
    }

    /** All pictures here start at -10 mm. */
    private static int column(double position, double scale) {
        return (int) Math.floor(position * scale) - (int) Math.floor(-10 * scale);
    }
}
