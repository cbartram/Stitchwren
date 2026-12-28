// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Designs {
    /** The sewing field of the SE700. */
    static final Bounds FIELD = new Bounds(-50, -50, 50, 50);
    /** Every character is as wide as six tenths of the size. */
    static final TextMeasure MEASURE = (text, size, bold) -> 0.6 * size * text.length();

    /** A rectangle of stitches between two corners, in the given number of parts. */
    static StitchPlan rectangle(double minX, double minY, double maxX, double maxY, int parts) {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < parts; i++) {
            ThreadColor thread = new ThreadColor(0x204060, "Thread " + (i + 1), "Brother", "" + (100 + i));
            blocks.add(new StitchBlock(thread, List.of(new Command.Jump(new Point(minX, minY)),
                    new Command.Stitch(new Point(minX, minY)), new Command.Stitch(new Point(maxX, minY)),
                    new Command.Stitch(new Point(maxX, maxY)), new Command.Stitch(new Point(minX, maxY)),
                    new Command.Stitch(new Point(minX, minY)))));
        }
        return new StitchPlan(blocks);
    }
}
