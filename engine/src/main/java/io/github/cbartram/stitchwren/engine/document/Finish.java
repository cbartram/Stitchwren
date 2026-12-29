// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.rules.Locks;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Locks the ends of the thread that the chain made, and cuts the thread before long jumps between them.
 *
 * <p>Between two stitches of the plan, the way of the needle is new when they come from different designs, from parts
 * that didn't follow each other in their file, or from two parts that are one block now, and when a step gave the
 * needle a new way there. In a layout of several designs the first and the last stitch count too, and in any layout a
 * first or last stitch that another part now holds. The thread ends at a new way when the thread changes, when it is
 * cut, or when the needle jumps farther than {@link StartingValues#LOCK_JUMP_MM}. Both sides of such an end are
 * locked, unless they are locked already. A jump farther than {@link StartingValues#TRIM_JUMP_MM} also gets a trim.
 * Everything else stays as it was, so applying this again changes nothing. A jump too short to be snipped, without a
 * trim, doesn't end a line, so a lock can go across it.
 *
 * <p>A lock is four small stitches to a point on the line and back, twice, see {@link Locks}. When the machine
 * wouldn't take that many stitches, the ends behind the longest ways are locked first, and the others are counted as
 * open.
 */
final class Finish implements PlanStep {
    private final int mostStitches;
    private final boolean partOfLayout;

    /** @param partOfLayout whether the designs are some of a layout of several, also when there is only one */
    Finish(boolean partOfLayout) {
        this(MachineProfiles.load(MachineProfiles.DEFAULT_ID).maxStitches(), partOfLayout);
    }

    Finish(int mostStitches, boolean partOfLayout) {
        this.mostStitches = mostStitches;
        this.partOfLayout = partOfLayout;
    }

    /** Whether the chain can make a new end of the thread in this document. */
    static boolean concerns(Document document) {
        return document.objects().size() > 1 || document.fewerThreadChanges()
                || document.fixes().stream().anyMatch(fix -> fix instanceof Correction.JoinSameThread
                        || fix instanceof Correction.SplitLongStitches);
    }

    @Override
    public Stitched apply(Stitched before, Document document) {
        if (before.traces().isEmpty()) {
            return before;
        }
        return new Work(before, document).finished();
    }

    /** One stitch of the plan: where it is in its block, and what it comes from. */
    private record Sewn(int block, int command, Point to, Trace trace) {
    }

    /** What goes around the commands of the plan. */
    private static final class Added {
        private boolean jumpBefore;
        private Point startLock;
        private Point endLock;
        private boolean trimAfter;
    }

    private final class Work {
        private final Stitched before;
        private final Document document;
        private final List<Sewn> sewn = new ArrayList<>();
        private final List<Added> added = new ArrayList<>();
        /** Whether the thread from the stitch before this one doesn't go on to it. */
        private final boolean[] broken;
        private final boolean[] lockStart;
        private final boolean[] lockEnd;
        /** How long the way of the needle is before each stitch, at a new end. */
        private final double[] ways;
        private final List<Wanted> wanted = new ArrayList<>();
        private int room;
        private int locks;
        private int open;

        private Work(Stitched before, Document document) {
            this.before = before;
            this.document = document;
            List<StitchBlock> blocks = before.plan().blocks();
            for (int b = 0; b < blocks.size(); b++) {
                List<Command> commands = blocks.get(b).commands();
                int stitch = 0;
                for (int c = 0; c < commands.size(); c++) {
                    if (commands.get(c) instanceof Command.Stitch(Point to)) {
                        sewn.add(new Sewn(b, c, to, before.traces().get(b).get(stitch++)));
                        added.add(new Added());
                    }
                }
            }
            broken = new boolean[sewn.size() + 1];
            lockStart = new boolean[sewn.size()];
            lockEnd = new boolean[sewn.size()];
            ways = new double[sewn.size() + 1];
            int count = sewn.size();
            // A plan that is over the limit already can't be saved, so it gets all of its locks.
            room = count > mostStitches ? Integer.MAX_VALUE : mostStitches - count;
        }

        private Stitched finished() {
            if (sewn.isEmpty()) {
                return before;
            }
            findEnds();
            lockEnds();
            return written();
        }

        /** Looks at the way to each stitch, and at the two ends of the whole plan. */
        private void findEnds() {
            boolean several = partOfLayout || document.objects().size() > 1;
            List<BlockRef> parts = parts();
            Map<BlockRef, Integer> places = IntStream.range(0, parts.size())
                    .boxed()
                    .collect(Collectors.toMap(parts::get, i -> i));
            for (int i = 0; i <= sewn.size(); i++) {
                Sewn from = i == 0 ? null : sewn.get(i - 1);
                Sewn next = i == sewn.size() ? null : sewn.get(i);
                if (from == null || next == null) {
                    broken[i] = true;
                    // The thread is cut at the start and the end of the sewing, however near the needle is.
                    ways[i] = Double.MAX_VALUE;
                    boolean fresh = several || (from == null
                            ? !next.trace().part().equals(parts.getFirst())
                            : !from.trace().part().equals(parts.getLast()));
                    if (fresh) {
                        mark(i);
                    }
                    continue;
                }
                Way way = way(from, next);
                boolean changes = from.block() != next.block();
                broken[i] = changes || way.cut || way.jumped > lockJump();
                if (!isNew(from, next, places) || !(changes || way.cut || way.length > lockJump())) {
                    continue;
                }
                broken[i] = true;
                mark(i);
                ways[i] = way.length;
                if (way.length > StartingValues.TRIM_JUMP_MM * 10 && !way.cut) {
                    added.get(i - 1).trimAfter = true;
                }
                if (way.length > StartingValues.TRIM_JUMP_MM * 10 && !way.jumps) {
                    added.get(i).jumpBefore = true;
                }
            }
        }

        private static double lockJump() {
            return StartingValues.LOCK_JUMP_MM * 10;
        }

        private void mark(int i) {
            if (i > 0) {
                lockEnd[i - 1] = true;
            }
            if (i < sewn.size()) {
                lockStart[i] = true;
            }
        }

        private static boolean isNew(Sewn from, Sewn next, Map<BlockRef, Integer> places) {
            BlockRef one = from.trace().part();
            BlockRef other = next.trace().part();
            if (next.trace().reached() || !one.object().equals(other.object())) {
                return true;
            }
            if (one.equals(other)) {
                return false;
            }
            // They followed each other in the file when no part with stitches lay between them.
            boolean followed = places.get(other) == places.get(one) + 1;
            return !followed || from.block() == next.block();
        }

        /** The parts of all designs that have stitches, in the order of their files. */
        private List<BlockRef> parts() {
            List<BlockRef> parts = new ArrayList<>();
            for (DesignObject object : document.objects()) {
                switch (object) {
                    case ImportedDesign design -> {
                        for (int i = 0; i < design.source().blocks().size(); i++) {
                            if (design.source().blocks().get(i).stitchCount() > 0) {
                                parts.add(new BlockRef(design.id(), i));
                            }
                        }
                    }
                }
            }
            return parts;
        }

        /**
         * The way of the needle from one stitch to the next, in units of 0.1 mm.
         *
         * @param length    of all its moves
         * @param cut       whether the thread is cut on it
         * @param jumped    of its jumps alone
         * @param jumps     whether there is a jump on it
         */
        private record Way(double length, boolean cut, double jumped, boolean jumps) {
        }

        private Way way(Sewn from, Sewn next) {
            List<StitchBlock> blocks = before.plan().blocks();
            Point needle = from.to();
            double length = 0;
            boolean cut = false;
            boolean jumps = false;
            for (int b = from.block(); b <= next.block(); b++) {
                List<Command> commands = blocks.get(b).commands();
                int first = b == from.block() ? from.command() + 1 : 0;
                int end = b == next.block() ? next.command() : commands.size();
                for (int c = first; c < end; c++) {
                    switch (commands.get(c)) {
                        case Command.Jump(Point to) -> {
                            length += units(needle, to);
                            needle = to;
                            jumps = true;
                        }
                        case Command.Trim _ -> cut = true;
                        case Command.Stitch _ -> throw new IllegalStateException("No stitch lies between two");
                    }
                }
            }
            return new Way(length + units(needle, next.to()), cut, length, jumps);
        }

        private static double units(Point from, Point to) {
            return Math.hypot(Math.round(to.x() * 10) - Math.round(from.x() * 10),
                    Math.round(to.y() * 10) - Math.round(from.y() * 10));
        }

        /** Goes through the lines of stitches, from one break of the thread to the next. */
        private void lockEnds() {
            List<int[]> lines = new ArrayList<>();
            int first = 0;
            for (int i = 1; i <= sewn.size(); i++) {
                if (broken[i]) {
                    lines.add(new int[] {first, i - 1});
                    first = i;
                }
            }
            handOn(lines);
            lines.forEach(line -> lockLine(line[0], line[1]));
            give();
        }

        /**
         * A lock that a line should get.
         *
         * @param stitch  the one that it is sewn after
         * @param atStart whether that is the start of the line
         * @param towards where its small stitches go
         * @param way     how long the way of the needle is at this end
         */
        private record Wanted(int stitch, boolean atStart, Point towards, double way) {
        }

        /** Gives out the locks while the machine takes more stitches, those behind the longest ways first. */
        private void give() {
            wanted.sort(Comparator.comparingDouble(Wanted::way).reversed());
            for (Wanted lock : wanted) {
                if (room < Locks.STITCHES) {
                    open++;
                    continue;
                }
                room -= Locks.STITCHES;
                locks++;
                if (lock.atStart()) {
                    added.get(lock.stitch()).startLock = lock.towards();
                } else {
                    added.get(lock.stitch()).endLock = lock.towards();
                }
            }
        }

        /**
         * A line too small to sew a lock on, such as a single needle point, hands the lock of its end to the line that
         * the thread goes on to with a jump. There it would be snipped.
         */
        private void handOn(List<int[]> lines) {
            for (int i = 0; i + 1 < lines.size(); i++) {
                int[] line = lines.get(i);
                int next = lines.get(i + 1)[0];
                if (lockStart[line[0]] && tooSmall(line) && jumpedOnly(next)) {
                    lockStart[line[0]] = false;
                    lockStart[next] = true;
                }
            }
            for (int i = lines.size() - 1; i > 0; i--) {
                int[] line = lines.get(i);
                int before = lines.get(i - 1)[1];
                if (lockEnd[line[1]] && tooSmall(line) && jumpedOnly(line[0])) {
                    lockEnd[line[1]] = false;
                    lockEnd[before] = true;
                }
            }
        }

        private boolean tooSmall(int[] line) {
            List<Point> points = points(line[0], line[1]);
            return Locks.towards(points).isEmpty() && Locks.towards(points.reversed()).isEmpty();
        }

        /** Whether only jumps lie before this stitch, so that the thread of the one before reaches it. */
        private boolean jumpedOnly(int i) {
            return sewn.get(i - 1).block() == sewn.get(i).block() && !way(sewn.get(i - 1), sewn.get(i)).cut;
        }

        private List<Point> points(int first, int last) {
            return sewn.subList(first, last + 1).stream().map(Sewn::to).toList();
        }

        private void lockLine(int first, int last) {
            if (!lockStart[first] && !lockEnd[last]) {
                return;
            }
            List<Point> forward = points(first, last);
            double length = 0;
            for (int i = 1; i < forward.size(); i++) {
                length += units(forward.get(i - 1), forward.get(i));
            }
            List<Point> backward = forward.reversed();
            // Both ends of a tiny line are in the same spot, so one lock holds them.
            if (length < StartingValues.TIE_OFF_REACH_MM * 10) {
                if (!Locks.locked(forward) && !Locks.locked(backward)) {
                    boolean fromStart = Locks.towards(backward).isEmpty()
                            || lockStart[first] && Locks.towards(forward).isPresent();
                    double way = Math.max(lockStart[first] ? ways[first] : 0, lockEnd[last] ? ways[last + 1] : 0);
                    want(fromStart ? first : last, fromStart, fromStart ? forward : backward, way);
                }
                return;
            }
            if (lockStart[first] && !Locks.locked(forward)) {
                want(first, true, forward, ways[first]);
            }
            if (lockEnd[last] && !Locks.locked(backward)) {
                want(last, false, backward, ways[last + 1]);
            }
        }

        /** Nothing is wanted for a line that no lock can be sewn along. */
        private void want(int stitch, boolean atStart, List<Point> line, double way) {
            Locks.towards(line).ifPresent(towards -> wanted.add(new Wanted(stitch, atStart, towards, way)));
        }

        private Stitched written() {
            List<StitchBlock> blocks = new ArrayList<>();
            List<List<Trace>> traces = new ArrayList<>();
            int next = 0;
            for (int b = 0; b < before.plan().blocks().size(); b++) {
                StitchBlock block = before.plan().blocks().get(b);
                List<Command> commands = new ArrayList<>(block.commands().size());
                List<Trace> traced = new ArrayList<>();
                List<Integer> lockPlaces = new ArrayList<>();
                List<Integer> sewnOn = new ArrayList<>();
                for (int c = 0; c < block.commands().size(); c++) {
                    Command command = block.commands().get(c);
                    if (block.sewnOn().contains(c)) {
                        sewnOn.add(commands.size());
                    }
                    if (!(command instanceof Command.Stitch(Point to))) {
                        commands.add(command);
                        continue;
                    }
                    Trace trace = sewn.get(next).trace();
                    Added around = added.get(next++);
                    if (around.jumpBefore) {
                        commands.add(new Command.Jump(to));
                    }
                    if (block.locks().contains(c)) {
                        lockPlaces.add(commands.size());
                    }
                    commands.add(command);
                    traced.add(trace);
                    for (Point lock : new Point[] {around.startLock, around.endLock}) {
                        if (lock != null) {
                            Trace inside = new Trace(trace.part(), false);
                            lockPlaces.add(commands.size());
                            for (Point at : List.of(lock, to, lock, to)) {
                                commands.add(new Command.Stitch(at));
                                traced.add(inside);
                            }
                        }
                    }
                    if (around.trimAfter) {
                        commands.add(new Command.Trim());
                    }
                }
                blocks.add(new StitchBlock(block.thread(), block.objectId(), commands, lockPlaces, sewnOn));
                traces.add(traced);
            }
            StitchPlan plan = new StitchPlan(blocks);
            // Also the trims that joining or another order of sewing added: what counts is what the files don't have.
            long inFiles = document.objects().stream()
                    .mapToLong(object -> switch (object) {
                        case ImportedDesign design -> trims(design.source());
                    })
                    .sum();
            int added = (int) Math.max(0, trims(plan) - inFiles);
            return new Stitched(plan, before.origins(), traces,
                    new Finishing(before.finishing().locks() + locks, added, open), before.reordered());
        }

        private static long trims(StitchPlan plan) {
            return plan.blocks().stream()
                    .flatMap(block -> block.commands().stream())
                    .filter(Command.Trim.class::isInstance)
                    .count();
        }
    }
}
