// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Several very short stitches in a row, which pile up thread in one spot.
 *
 * <p>A line is a run of stitches without a jump to another place, a trim or a thread change. Jumps that end where they
 * started don't break it, because a file may not keep them. The first needle point of a line has no length. Short
 * stitches near either end of a line tie the thread off and are left alone, see
 * {@link StartingValues#TIE_OFF_REACH_MM}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ShortStitches {
    private static final double LIMIT = StartingValues.SHORT_STITCH_MM * 10;
    private static final double REACH = StartingValues.TIE_OFF_REACH_MM * 10;

    /** How many stitches belong to a run of short ones. */
    public static int count(StitchPlan plan) {
        int count = 0;
        for (StitchBlock block : plan.blocks()) {
            List<Point> line = new ArrayList<>();
            Point needle = null;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (!line.isEmpty() && !Grid.same(needle, line.getLast())) {
                            count += crowded(line).cardinality();
                            line.clear();
                        }
                        line.add(to);
                        needle = to;
                    }
                    case Command.Jump(Point to) -> needle = to;
                    case Command.Trim _ -> {
                        count += crowded(line).cardinality();
                        line.clear();
                    }
                }
            }
            count += crowded(line).cardinality();
        }
        return count;
    }

    /**
     * Leaves out needle points inside each run of short stitches. A point that is left out is less than
     * {@link StartingValues#SHORT_STITCH_MM} from a point that stays, and each run still ends where it did. A jump
     * that comes back to where it started goes away with the point it started at.
     */
    public static StitchPlan merge(StitchPlan plan) {
        List<StitchBlock> blocks = new ArrayList<>(plan.blocks().size());
        for (StitchBlock block : plan.blocks()) {
            List<Command> commands = new ArrayList<>(block.commands().size());
            Line line = new Line();
            List<Command> jumps = new ArrayList<>();
            Point needle = null;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (!line.points.isEmpty() && Grid.same(needle, line.points.getLast())) {
                            line.jumpsAfter.put(line.points.size() - 1, List.copyOf(jumps));
                        } else {
                            line.mergeInto(commands);
                            commands.addAll(jumps);
                        }
                        jumps.clear();
                        line.points.add(to);
                        needle = to;
                    }
                    case Command.Jump(Point to) -> {
                        jumps.add(command);
                        needle = to;
                    }
                    case Command.Trim _ -> {
                        line.mergeInto(commands);
                        commands.addAll(jumps);
                        jumps.clear();
                        commands.add(command);
                    }
                }
            }
            line.mergeInto(commands);
            commands.addAll(jumps);
            blocks.add(new StitchBlock(block.thread(), commands));
        }
        return new StitchPlan(blocks);
    }

    /** The needle points of one line, and the jumps that leave a point and come back to it. */
    private static final class Line {
        private final List<Point> points = new ArrayList<>();
        private final Map<Integer, List<Command>> jumpsAfter = new HashMap<>();

        /** Writes the line with its short runs merged, and empties it. */
        private void mergeInto(List<Command> into) {
            BitSet crowded = crowded(points);
            Point kept = null;
            for (int i = 0; i < points.size(); i++) {
                Point to = points.get(i);
                boolean endOfRun = !crowded.get(i + 1);
                if (!crowded.get(i) || endOfRun || Grid.length(kept, to) >= LIMIT) {
                    into.add(new Command.Stitch(to));
                    into.addAll(jumpsAfter.getOrDefault(i, List.of()));
                    kept = to;
                }
            }
            points.clear();
            jumpsAfter.clear();
        }
    }

    /** Marks each stitch of the line, by the index of the point it ends at, that is part of a run of short ones. */
    private static BitSet crowded(List<Point> line) {
        BitSet crowded = new BitSet(line.size());
        double total = 0;
        for (int i = 1; i < line.size(); i++) {
            total += Grid.length(line.get(i - 1), line.get(i));
        }
        double sewn = 0;
        int run = 0;
        for (int i = 1; i < line.size(); i++) {
            double length = Grid.length(line.get(i - 1), line.get(i));
            boolean tiesOff = sewn < REACH || total - sewn - length < REACH;
            sewn += length;
            run = length < LIMIT && !tiesOff ? run + 1 : 0;
            if (run == StartingValues.SHORT_STITCHES_IN_A_ROW) {
                crowded.set(i - run + 1, i + 1);
            } else if (run > StartingValues.SHORT_STITCHES_IN_A_ROW) {
                crowded.set(i);
            }
        }
        return crowded;
    }
}
