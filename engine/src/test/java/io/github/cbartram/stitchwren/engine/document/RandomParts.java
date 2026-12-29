// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Designs made of many small parts that often overlap, with everything that a file can do between them: parts without
 * a jump to their start, jumps and trims inside, single stitches, parts that sew nothing and threads that only differ
 * in their number.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class RandomParts {
    static final List<ThreadColor> THREADS = List.of(
            new ThreadColor(0xD02030, "Red", "Brother", "800"), new ThreadColor(0xD02030, "Red", "Other", "800"),
            new ThreadColor(0x2040C0, "Blue", "Brother", "405"), new ThreadColor(0x209040, "Green", "", ""),
            new ThreadColor(0xF0C000, "Yellow", "", ""));

    /** @param side the width and height of the square that the parts start in, in steps of 0.1 mm */
    static StitchPlan plan(long seed, int parts, int side) {
        Random random = new Random(seed);
        int threads = 1 + random.nextInt(THREADS.size());
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < parts; i++) {
            List<Command> commands = new ArrayList<>();
            int x = random.nextInt(side) - side / 2;
            int y = random.nextInt(side) - side / 2;
            if (random.nextInt(4) > 0) {
                commands.add(new Command.Jump(point(x, y)));
            }
            int length = random.nextInt(10) == 0 ? 0 : 1 + random.nextInt(12);
            for (int stitch = 0; stitch < length; stitch++) {
                commands.add(new Command.Stitch(point(x, y)));
                x += random.nextInt(61) - 30;
                y += random.nextInt(61) - 30;
                int between = random.nextInt(12);
                if (between == 0) {
                    commands.add(new Command.Trim());
                }
                if (between <= 1) {
                    x += random.nextInt(161) - 80;
                    commands.add(new Command.Jump(point(x, y)));
                }
            }
            if (random.nextInt(3) == 0) {
                commands.add(new Command.Trim());
            }
            blocks.add(new StitchBlock(THREADS.get(random.nextInt(threads)), commands));
        }
        return new StitchPlan(blocks);
    }

    private static Point point(int x, int y) {
        return new Point(x / 10.0, y / 10.0);
    }
}
