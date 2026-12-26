// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Stitches that are longer than the thread should span. A stitch is measured from wherever the needle is, which after
 * a jump is the place it jumped to.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LongStitches {
    private static final double LIMIT = StartingValues.LONG_STITCH_MM * 10;
    /** Far more parts than any design can have. Above this the rounding of the parts isn't checked. */
    private static final int MANY_PARTS = 10_000;

    public static int count(StitchPlan plan) {
        int count = 0;
        Point needle = Point.ORIGIN;
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (isLong(needle, to)) {
                            count++;
                        }
                        needle = to;
                    }
                    case Command.Jump(Point to) -> needle = to;
                    case Command.Trim _ -> {
                    }
                }
            }
        }
        return count;
    }

    /** How many stitches the plan has after {@link #split}. */
    public static long countAfterSplit(StitchPlan plan) {
        long count = 0;
        Point needle = Point.ORIGIN;
        for (StitchBlock block : plan.blocks()) {
            Point sewnAt = null;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        count += inLine(sewnAt, needle) && isLong(needle, to) ? parts(needle, to) : 1;
                        needle = to;
                        sewnAt = to;
                    }
                    case Command.Jump(Point to) -> needle = to;
                    case Command.Trim _ -> sewnAt = null;
                }
            }
        }
        return count;
    }

    /**
     * Sews every long stitch in equal parts along the same line, ending at the same place. A stitch sews a line only
     * when the needle is where the last stitch of the thread left it. After a jump to another place, a trim or a
     * thread change the needle has not gone down yet, so a long move there becomes a jump.
     */
    public static StitchPlan split(StitchPlan plan) {
        List<StitchBlock> blocks = new ArrayList<>(plan.blocks().size());
        Point needle = Point.ORIGIN;
        for (StitchBlock block : plan.blocks()) {
            List<Command> commands = new ArrayList<>(block.commands().size());
            Point sewnAt = null;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (isLong(needle, to)) {
                            if (inLine(sewnAt, needle)) {
                                int parts = parts(needle, to);
                                for (int part = 1; part < parts; part++) {
                                    commands.add(new Command.Stitch(between(needle, to, part, parts)));
                                }
                            } else {
                                commands.add(new Command.Jump(to));
                            }
                        }
                        commands.add(command);
                        needle = to;
                        sewnAt = to;
                    }
                    case Command.Jump(Point to) -> {
                        commands.add(command);
                        needle = to;
                    }
                    case Command.Trim _ -> {
                        commands.add(command);
                        sewnAt = null;
                    }
                }
            }
            blocks.add(new StitchBlock(block.thread(), commands));
        }
        return new StitchPlan(blocks);
    }

    /** @param sewnAt the last stitch of the thread since it was cut, or null when there is none */
    private static boolean inLine(Point sewnAt, Point needle) {
        return sewnAt != null && Grid.same(sewnAt, needle);
    }

    static boolean isLong(Point from, Point to) {
        return Grid.length(from, to) > LIMIT;
    }

    /** The fewest equal parts that are all short enough after their ends are rounded. */
    private static int parts(Point from, Point to) {
        int parts = (int) Math.min(Integer.MAX_VALUE, Math.ceil(Grid.length(from, to) / LIMIT));
        while (parts < MANY_PARTS && !allShortEnough(from, to, parts)) {
            parts++;
        }
        return parts;
    }

    private static boolean allShortEnough(Point from, Point to, int parts) {
        Point last = from;
        for (int part = 1; part <= parts; part++) {
            Point next = part == parts ? to : between(from, to, part, parts);
            if (isLong(last, next)) {
                return false;
            }
            last = next;
        }
        return true;
    }

    private static Point between(Point from, Point to, int part, int parts) {
        double share = (double) part / parts;
        return new Point(from.x() + (to.x() - from.x()) * share, from.y() + (to.y() - from.y()) * share);
    }
}
