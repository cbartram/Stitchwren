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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SewnBlockTest {
    private static final Bounds FIELD = new Bounds(-9, -9, 9, 9);

    /** Thousands of stitches over each other, so that blocks have kept pictures. */
    private static StitchPlan dense() {
        Random random = new Random(7);
        List<StitchBlock> blocks = new ArrayList<>();
        for (int color : new int[] {0xC03020, 0x2050B0, 0x208040}) {
            List<Command> commands = new ArrayList<>();
            double x = 0;
            double y = 0;
            for (int i = 0; i < 2000; i++) {
                if (i % 300 == 0) {
                    commands.add(new Command.Jump(new Point(x, y)));
                }
                x = Math.clamp(x + random.nextDouble() * 4 - 2, -8, 8);
                y = Math.clamp(y + random.nextDouble() * 4 - 2, -8, 8);
                commands.add(new Command.Stitch(new Point(x, y)));
            }
            blocks.add(new StitchBlock(new ThreadColor(color, "", "", ""), commands));
        }
        return new StitchPlan(blocks);
    }

    private static StitchPlan first(StitchPlan plan, int stitches) {
        List<StitchBlock> blocks = new ArrayList<>();
        int left = stitches;
        for (StitchBlock block : plan.blocks()) {
            List<Command> commands = new ArrayList<>();
            for (Command command : block.commands()) {
                if (left == 0) {
                    break;
                }
                commands.add(command);
                if (command instanceof Command.Stitch) {
                    left--;
                }
            }
            blocks.add(block.withCommands(commands));
        }
        return new StitchPlan(blocks);
    }

    @ParameterizedTest
    @CsvSource({"3.3, false", "5, false", "12.5, false", "30, false", "5, true", "30, true"})
    void withAllStitchesItIsTheNormalPicture(double scale, boolean flat) {
        PreparedPlan plan = PreparedPlan.of(dense());
        RenderOptions options = new RenderOptions(0xF6F3EC, Optional.of(FIELD), true, flat);

        assertThat(worst(plan, plan, plan.count(), scale, options)).isZero();
    }

    @ParameterizedTest
    @CsvSource({"3.3, false", "12.5, false", "30, false", "30, true"})
    void partWayItIsThePictureOfAPlanThatEndsThere(double scale, boolean flat) {
        StitchPlan whole = dense();
        PreparedPlan plan = PreparedPlan.of(whole);
        RenderOptions options = new RenderOptions(0xF6F3EC, Optional.of(FIELD), true, flat);

        for (int stitches : new int[] {0, 1, 257, 2000, 2001, 4100, 5999, 700}) {
            PreparedPlan prefix = PreparedPlan.of(first(whole, stitches));
            assertThat(plan.piecesWithin(stitches)).isEqualTo(prefix.count());
            assertThat(worst(plan, prefix, prefix.count(), scale, options)).as("%d stitches", stitches)
                    .isLessThan(0.01);
        }
    }

    /** The share of the pixels in which the blocks differ clearly from one picture of the expected plan. */
    private static double worst(PreparedPlan plan, PreparedPlan expected, int pieces, double scale,
                                RenderOptions options) {
        int side = 4 * SewnBlock.sizeFor(scale);
        BufferedImage picture = PlanRenderer.render(expected, new PixelArea(-side / 2, -side / 2, side, side, scale),
                options);
        int size = SewnBlock.sizeFor(scale);
        int differ = 0;
        int exact = pieces == plan.count() ? 0 : 24;
        for (int by = 0; by < 4; by++) {
            for (int bx = 0; bx < 4; bx++) {
                int[] pixels = new int[size * size];
                new SewnBlock(plan, new PixelArea(-side / 2 + bx * size, -side / 2 + by * size, size, size, scale),
                        options).draw(pieces, pixels, true);
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        int want = picture.getRGB(bx * size + x, by * size + y);
                        int got = pixels[y * size + x];
                        for (int shift = 0; shift <= 16; shift += 8) {
                            if (Math.abs((want >> shift & 0xFF) - (got >> shift & 0xFF)) > exact) {
                                differ++;
                                break;
                            }
                        }
                    }
                }
            }
        }
        return (double) differ / (side * side);
    }
}
