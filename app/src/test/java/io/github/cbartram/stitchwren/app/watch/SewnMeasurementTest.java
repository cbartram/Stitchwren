// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import io.github.cbartram.stitchwren.app.hoop.MeasureDesign;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.Arrays;
import java.util.Random;
import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * What one step of dragging costs with 100,000 stitches on a canvas of 1440 x 900 at 200 %. Run it with the
 * environment variable {@code STITCHWREN_MEASURE} set, see docs/drawing-experiment.md.
 */
@EnabledIfEnvironmentVariable(named = "STITCHWREN_MEASURE", matches = ".+")
class SewnMeasurementTest {
    private static final int ALL = 100_000;
    private static final int STEPS = 120;

    @Test
    void steps() {
        StitchPlan plan = MeasureDesign.create(ALL);
        Bounds field = new Bounds(-50, -50, 50, 50);
        for (int threads : new int[] {30, 4}) {
            for (double scale : new double[] {16, 60}) {
                for (boolean flat : new boolean[] {false, true}) {
                    try (SewnScheduler sewn = new SewnScheduler(Runnable::run, _ -> { }, threads)) {
                        SewnScheduler.Look look = new SewnScheduler.Look(plan, scale, field, 0xF6F3EC, flat);
                        System.out.printf("%d threads, %.0f px/mm%s%n", threads, scale, flat ? ", flat" : "");
                        long start = System.nanoTime();
                        sewn.draw(request(look, ALL - 1));
                        System.out.printf("  first frame %.0f ms%n", (System.nanoTime() - start) / 1e6);
                        report(sewn, look, "forward", i -> 20_000 + 100 * i);
                        report(sewn, look, "backward", i -> 80_000 - 100 * i);
                        Random random = new Random(1);
                        report(sewn, look, "anywhere", _ -> random.nextInt(ALL));
                        report(sewn, look, "anywhere again", _ -> random.nextInt(ALL));
                        report(sewn, look, "playing", i -> 50_000 + 55 * i);
                        System.out.printf("  kept %d MB%n", sewn.keptBytes() >> 20);
                    }
                }
            }
        }
    }

    private static SewnScheduler.Request request(SewnScheduler.Look look, int stitches) {
        return new SewnScheduler.Request(look, 0, 0, 2880, 1800, stitches);
    }

    private static void report(SewnScheduler sewn, SewnScheduler.Look look, String name, IntUnaryOperator at) {
        long[] times = new long[STEPS];
        for (int i = 0; i < STEPS; i++) {
            SewnScheduler.Request request = request(look, at.applyAsInt(i));
            long start = System.nanoTime();
            sewn.draw(request);
            times[i] = System.nanoTime() - start;
        }
        Arrays.sort(times);
        System.out.printf("  %-15s median %5.1f ms, 95%% %5.1f ms%n", name, times[STEPS / 2] / 1e6,
                times[STEPS * 95 / 100] / 1e6);
    }
}
