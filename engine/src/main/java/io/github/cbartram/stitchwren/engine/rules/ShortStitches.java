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
 *
 * <p>A lock that the finishing added takes up that reach, and a file doesn't say which stitches were added. So where a
 * line begins or ends with stitches that look like such a lock, the first short stitches within the same reach behind it
 * tie the thread off too, when there are at most {@link StartingValues#TIE_OFF_STITCHES_BEHIND_A_LOCK} of them in a row
 * and none is shorter than {@link StartingValues#SHORTEST_TIE_OFF_STITCH_MM}.
 *
 * <p>The stitches of a lock that the finishing added are passed over, see {@link StitchBlock#locks()}, so a line is
 * measured as it was before. A line also ends where the thread sews on into another part.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ShortStitches {
    private static final double LIMIT = StartingValues.SHORT_STITCH_MM * 10;
    private static final double REACH = StartingValues.TIE_OFF_REACH_MM * 10;
    private static final double SHORTEST_TIE_OFF = StartingValues.SHORTEST_TIE_OFF_STITCH_MM * 10;

    /** How many stitches belong to a run of short ones. */
    public static int count(StitchPlan plan) {
        int count = 0;
        for (StitchBlock block : plan.blocks()) {
            List<Point> line = new ArrayList<>();
            Point needle = null;
            for (int i = 0; i < block.commands().size(); i++) {
                if (block.sewnOn().contains(i)) {
                    count += crowded(line).cardinality();
                    line.clear();
                }
                if (block.locks().contains(i)) {
                    // A lock ends where it began, so the line goes on as if it weren't there.
                    i += Locks.STITCHES - 1;
                    continue;
                }
                switch (block.commands().get(i)) {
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
     * that comes back to where it started goes away with the point it started at. A lock at an end of a line stays as
     * it is, one that the finishing added and one of the file.
     */
    public static StitchPlan merge(StitchPlan plan) {
        List<StitchBlock> blocks = new ArrayList<>(plan.blocks().size());
        for (StitchBlock block : plan.blocks()) {
            List<Command> commands = new ArrayList<>(block.commands().size());
            Line line = new Line();
            List<Command> jumps = new ArrayList<>();
            Point needle = null;
            List<Integer> locks = new ArrayList<>();
            List<Integer> sewnOn = new ArrayList<>();
            for (int i = 0; i < block.commands().size(); i++) {
                if (block.sewnOn().contains(i)) {
                    line.mergeInto(commands, locks);
                    commands.addAll(jumps);
                    jumps.clear();
                    sewnOn.add(commands.size());
                }
                if (block.locks().contains(i)) {
                    line.locksAfter.put(line.points.size() - 1,
                            block.commands().subList(i, i + Locks.STITCHES));
                    i += Locks.STITCHES - 1;
                    continue;
                }
                Command command = block.commands().get(i);
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (!line.points.isEmpty() && Grid.same(needle, line.points.getLast())) {
                            line.jumpsAfter.put(line.points.size() - 1, List.copyOf(jumps));
                        } else {
                            line.mergeInto(commands, locks);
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
                        line.mergeInto(commands, locks);
                        commands.addAll(jumps);
                        jumps.clear();
                        commands.add(command);
                    }
                }
            }
            line.mergeInto(commands, locks);
            commands.addAll(jumps);
            blocks.add(new StitchBlock(block.thread(), block.objectId(), commands, locks, sewnOn));
        }
        return new StitchPlan(blocks);
    }

    /** The needle points of one line, and the jumps that leave a point and come back to it. */
    private static final class Line {
        private final List<Point> points = new ArrayList<>();
        private final Map<Integer, List<Command>> jumpsAfter = new HashMap<>();
        private final Map<Integer, List<Command>> locksAfter = new HashMap<>();

        /** Writes the line with its short runs merged, and empties it. */
        private void mergeInto(List<Command> into, List<Integer> locks) {
            BitSet crowded = crowded(points);
            keepLocks(crowded, Locks.lockedFrom(points), 1);
            keepLocks(crowded, Locks.lockedFrom(points.reversed()), -1);
            Point kept = null;
            for (int i = 0; i < points.size(); i++) {
                Point to = points.get(i);
                boolean endOfRun = !crowded.get(i + 1);
                if (!crowded.get(i) || endOfRun || locksAfter.containsKey(i) || Grid.length(kept, to) >= LIMIT) {
                    into.add(new Command.Stitch(to));
                    if (locksAfter.containsKey(i)) {
                        locks.add(into.size());
                        into.addAll(locksAfter.get(i));
                    }
                    into.addAll(jumpsAfter.getOrDefault(i, List.of()));
                    kept = to;
                }
            }
            points.clear();
            jumpsAfter.clear();
            locksAfter.clear();
        }

        /**
         * Takes the needle points of the lock at one end out of those that may go.
         *
         * @param from where the lock begins, counted from that end, or -1
         * @param way  1 to count from the start of the line, -1 from its end
         */
        private void keepLocks(BitSet crowded, int from, int way) {
            for (int i = from; from >= 0 && i < from + Locks.STITCHES + 1; i++) {
                crowded.clear(way > 0 ? i : points.size() - 1 - i);
            }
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
        BitSet fromStart = tiedOffBehindLock(line);
        BitSet fromEnd = tiedOffBehindLock(line.reversed());
        fromStart.stream().forEach(crowded::clear);
        // The stitch that ends at point i of the reversed line ends at point size - i of the line.
        fromEnd.stream().forEach(i -> crowded.clear(line.size() - i));
        return crowded;
    }

    /** The stitches that tie the thread off behind a lock at the start of the line, by the point each ends at. */
    private static BitSet tiedOffBehindLock(List<Point> line) {
        BitSet tieOff = new BitSet();
        if (!Locks.beginsAsAdded(line)) {
            return tieOff;
        }
        int first = Locks.STITCHES + 1;
        double behind = 0;
        while (first < line.size() && behind < REACH && Grid.length(line.get(first - 1), line.get(first)) >= LIMIT) {
            behind += Grid.length(line.get(first - 1), line.get(first));
            first++;
        }
        if (behind >= REACH) {
            return tieOff;
        }
        int end = first;
        boolean sure = true;
        while (end < line.size() && Grid.length(line.get(end - 1), line.get(end)) < LIMIT) {
            sure &= Grid.length(line.get(end - 1), line.get(end)) >= SHORTEST_TIE_OFF;
            end++;
        }
        if (sure && end - first <= StartingValues.TIE_OFF_STITCHES_BEHIND_A_LOCK) {
            tieOff.set(first, end);
        }
        return tieOff;
    }
}
