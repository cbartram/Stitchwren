// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli.sewtest;

import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.formats.pes.PesForm;
import java.util.List;

/**
 * One file that answers one question about the real machine. The questions are in docs/sewing-checklist.md.
 */
record SewTest(String name, StitchPlan plan, DesignCodec codec, String extension) {
    private static final ThreadColor BLUE = preset(2);
    private static final ThreadColor RED = preset(5);
    private static final int LARGE_STITCHES = 99_000;
    private static final double LARGE_SIZE = 96;

    static List<SewTest> all() {
        return List.of(
                pes("T1_FLIP", letterF()),
                new SewTest("T2_FULL", letterF(), new PesCodec(PesForm.FULL), "pes"),
                pes("T3_EDGE", new Pen(BLUE).square(0, 0, 100).finish()),
                pes("T4_EDGE99", new Pen(BLUE).square(0, 0, 99).finish()),
                pes("T5_OFFSET", new Pen(BLUE).square(30, 0, 15).finish()),
                pes("T6_TRIM", trims()),
                pes("T7_COLORS", colors()),
                pes("T8_LARGE", large()),
                new SewTest("T9_DST", letterF(), new DstCodec(), "dst"));
    }

    private static SewTest pes(String name, StitchPlan plan) {
        return new SewTest(name, plan, new PesCodec(PesForm.SMALLEST), "pes");
    }

    /** 40 mm tall. An F looks different in every mirrored or rotated position. */
    private static StitchPlan letterF() {
        return new Pen(BLUE)
                .satin(new Point(-10, -20), new Point(-10, 20), 6)
                .changeThread(RED)
                .satin(new Point(-8, -17), new Point(13, -17), 6)
                .trim()
                .satin(new Point(-8, 0), new Point(8, 0), 6)
                .finish();
    }

    /** The upper row has a trim after each square, and the lower row has jumps only. */
    private static StitchPlan trims() {
        return new Pen(BLUE)
                .square(-15, -10, 5).trim().square(0, -10, 5).trim().square(15, -10, 5).trim()
                .square(-15, 10, 5).square(0, 10, 5).square(15, 10, 5)
                .finish();
    }

    /** Bars 7 and 8 are two reds whose nearest preset is the same, so one of them has to move to another preset. */
    private static StitchPlan colors() {
        List<ThreadColor> threads = List.of(preset(20), preset(2), preset(37), preset(13), preset(62), preset(55),
                new ThreadColor(0xEE1C25, "Test red A", "", ""), new ThreadColor(0xE81A20, "Test red B", "", ""),
                preset(16), preset(24), preset(43), preset(32));
        Pen pen = new Pen(threads.getFirst());
        for (int i = 0; i < threads.size(); i++) {
            if (i > 0) {
                pen.changeThread(threads.get(i));
            }
            double x = (i - (threads.size() - 1) / 2.0) * 7;
            pen.satin(new Point(x, -5), new Point(x, 5), 4);
        }
        return pen.finish();
    }

    /** An even grid of tiny stitches that never uses a hole twice. Still far too dense to sew, so only for loading. */
    private static StitchPlan large() {
        int perRow = 300;
        int rows = LARGE_STITCHES / perRow;
        Pen pen = new Pen(BLUE);
        for (int row = 0; row < rows; row++) {
            double y = LARGE_SIZE * ((double) row / (rows - 1) - 0.5);
            for (int i = 0; i < perRow; i++) {
                double along = LARGE_SIZE * ((double) i / (perRow - 1) - 0.5);
                Point to = new Point(row % 2 == 0 ? along : -along, y);
                if (row == 0 && i == 0) {
                    pen.jumpTo(to);
                } else {
                    pen.stitch(to);
                }
            }
        }
        return pen.finish();
    }

    private static ThreadColor preset(int number) {
        return PecPalette.threads().get(number - 1);
    }
}
