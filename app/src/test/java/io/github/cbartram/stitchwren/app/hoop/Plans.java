// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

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
final class Plans {
    static ThreadColor thread(int rgb) {
        return new ThreadColor(rgb, "test", "", "");
    }

    /** One horizontal line through the hoop center for each color, each 2 mm below the one before. */
    static StitchPlan lines(int... colors) {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < colors.length; i++) {
            blocks.add(new StitchBlock(thread(colors[i]), List.of(new Command.Jump(new Point(-20, 2 * i)),
                    new Command.Stitch(new Point(-20, 2 * i)), new Command.Stitch(new Point(20, 2 * i)))));
        }
        return new StitchPlan(blocks);
    }
}
