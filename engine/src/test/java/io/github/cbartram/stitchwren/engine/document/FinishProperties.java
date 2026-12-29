// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.rules.LongStitches;
import io.github.cbartram.stitchwren.engine.rules.ShortStitches;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

/**
 * Random layouts with every kind of change. The check here finds each new end of the thread on its own, from the plan
 * that each design has alone, and looks for the small stitches of a lock in what comes out.
 */
class FinishProperties {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

    /** A needle point in the steps of a file. */
    private record At(long x, long y) {
        static At of(Point point) {
            return new At(Math.round(point.x() * 10), Math.round(point.y() * 10));
        }

        double to(At other) {
            return Math.hypot(other.x - x, other.y - y);
        }
    }

    /**
     * One stitch, and what lies between it and the stitch before.
     *
     * @param block  its block
     * @param trim   whether the thread is cut before it
     * @param way    the length of the needle's way to it, in units
     * @param jumped whether a jump lies before it
     */
    private record Stitch(At at, int block, boolean trim, double way, boolean jumped) {
    }

    private static List<Stitch> stitches(StitchPlan plan) {
        List<Stitch> stitches = new ArrayList<>();
        boolean trim = false;
        boolean jumped = false;
        double way = 0;
        At needle = null;
        for (int b = 0; b < plan.blocks().size(); b++) {
            for (Command command : plan.blocks().get(b).commands()) {
                switch (command) {
                    case Command.Trim _ -> trim = true;
                    case Command.Jump(Point to) -> {
                        way += needle == null ? 0 : needle.to(At.of(to));
                        needle = At.of(to);
                        jumped = true;
                    }
                    case Command.Stitch(Point to) -> {
                        way += needle == null ? 0 : needle.to(At.of(to));
                        needle = At.of(to);
                        stitches.add(new Stitch(needle, b, trim, way, jumped));
                        trim = false;
                        jumped = false;
                        way = 0;
                    }
                }
            }
        }
        return stitches;
    }

    /**
     * Walks of stitches of 1.6 to 3 mm that only go to the right, so that no end is locked by itself and no hole is
     * used twice. Each part has at least two stitches, so it has something to lock along.
     */
    private static StitchPlan walks(Random random) {
        List<StitchBlock> blocks = new ArrayList<>();
        int parts = 1 + random.nextInt(4);
        for (int p = 0; p < parts; p++) {
            List<Command> commands = new ArrayList<>();
            int lines = 1 + random.nextInt(2);
            int x = random.nextInt(500) - 300;
            int y = random.nextInt(600) - 300;
            for (int line = 0; line < lines; line++) {
                commands.add(new Command.Jump(point(x, y)));
                int length = 3 + random.nextInt(4);
                for (int i = 0; i < length; i++) {
                    commands.add(new Command.Stitch(point(x, y)));
                    x += 16 + random.nextInt(14);
                    y += random.nextInt(9) - 4;
                }
                x = random.nextInt(500) - 300;
                y = random.nextInt(600) - 300;
                if (line + 1 < lines && random.nextBoolean()) {
                    commands.add(new Command.Trim());
                }
            }
            blocks.add(new StitchBlock(RandomParts.THREADS.get(random.nextInt(3)), commands));
        }
        return new StitchPlan(blocks);
    }

    /** Anything: tiny stitches, one stitch, none at all, the same hole again, jumps and trims anywhere. */
    private static StitchPlan anything(Random random) {
        List<StitchBlock> blocks = new ArrayList<>();
        int parts = 1 + random.nextInt(4);
        for (int p = 0; p < parts; p++) {
            List<Command> commands = new ArrayList<>();
            int edge = random.nextInt(4) == 0 ? 500 : 300;
            int x = random.nextBoolean() ? edge : random.nextInt(2 * edge) - edge;
            int y = random.nextBoolean() ? -edge : random.nextInt(2 * edge) - edge;
            if (random.nextInt(6) == 0) {
                blocks.addAll(satinOrRun(random).blocks());
                continue;
            }
            if (random.nextInt(4) > 0) {
                commands.add(new Command.Jump(point(x, y)));
            }
            int length = random.nextInt(8) == 0 ? 0 : 1 + random.nextInt(10);
            int size = new int[] {2, 3, 8, 30, 150}[random.nextInt(5)];
            for (int i = 0; i < length; i++) {
                commands.add(new Command.Stitch(point(x, y)));
                x = Math.clamp(x + random.nextInt(2 * size + 1) - size, -500, 500);
                y = Math.clamp(y + random.nextInt(2 * size + 1) - size, -500, 500);
                int between = random.nextInt(20);
                if (between == 0) {
                    commands.add(new Command.Trim());
                } else if (between == 1) {
                    commands.add(new Command.Jump(point(x, y)));
                }
            }
            blocks.add(new StitchBlock(RandomParts.THREADS.get(random.nextInt(3)), commands));
        }
        return new StitchPlan(blocks);
    }

    /**
     * One line that no lock of its own holds: a satin with 0.1 to 0.5 mm from row to row, or a run with stitches of 0.1
     * to 3 mm. Often a jump too short to be snipped follows its first needle point, or comes before its last.
     */
    private static StitchPlan satinOrRun(Random random) {
        List<Point> points = new ArrayList<>();
        int count = 20 + random.nextInt(40);
        boolean satin = random.nextBoolean();
        int width = 8 + random.nextInt(23);
        double step = satin ? (1 + random.nextInt(5)) / 2.0 : 1 + random.nextInt(random.nextBoolean() ? 5 : 30);
        double angle = random.nextBoolean() ? 0 : random.nextDouble(2 * Math.PI);
        for (int i = 0; i < count; i++) {
            double along = i * step;
            double across = satin && i % 2 == 1 ? width : 0;
            points.add(point((int) Math.round(along * Math.cos(angle) - across * Math.sin(angle)),
                    (int) Math.round(along * Math.sin(angle) + across * Math.cos(angle))));
        }
        List<Command> commands = new ArrayList<>(List.of(new Command.Jump(points.getFirst())));
        points.forEach(at -> commands.add(new Command.Stitch(at)));
        if (random.nextBoolean()) {
            Point first = points.getFirst();
            commands.add(2, new Command.Jump(new Point(first.x() + (1 + random.nextInt(9)) / 10.0, first.y())));
        }
        if (random.nextBoolean()) {
            Point last = points.getLast();
            commands.add(commands.size() - 1,
                    new Command.Jump(new Point(last.x(), last.y() + (1 + random.nextInt(9)) / 10.0)));
        }
        return new StitchPlan(List.of(new StitchBlock(RandomParts.THREADS.get(random.nextInt(3)), commands)));
    }

    /**
     * Whether an end holds, judged apart from the rules of the app: near the end of the thread there is a hole that the
     * needle is back in four stitches later, after it was elsewhere. A satin moves on with each row and a run only goes
     * forward, so only a lock or a pile of thread does that.
     */
    private static boolean holds(List<Point> fromEnd) {
        double thread = 0;
        for (int k = 0; k + 4 < fromEnd.size() && thread < 15; k++) {
            At hole = At.of(fromEnd.get(k));
            if (hole.equals(At.of(fromEnd.get(k + 4))) && !hole.equals(At.of(fromEnd.get(k + 1)))) {
                return true;
            }
            thread += hole.to(At.of(fromEnd.get(k + 1)));
        }
        return false;
    }

    @Property(tries = 50000)
    void everyEndOfASatinOrARunHolds(@ForAll long seed) {
        Random random = new Random(seed);
        Document document = Document.EMPTY;
        int designs = 2 + random.nextInt(2);
        for (int i = 0; i < designs; i++) {
            Transform transform = new Transform((random.nextInt(201) - 100) * 100, (random.nextInt(201) - 100) * 100,
                    random.nextBoolean() ? 0 : random.nextInt(360_000), random.nextBoolean(),
                    random.nextBoolean() ? 1 : new double[] {0.2, 0.5, 0.75, 2, 5}[random.nextInt(5)]);
            document = document.add(PlanChainTest.file("s" + i + ".pes"), satinOrRun(random), transform);
        }

        Stitched result = PlanChain.run(document);

        for (StitchBlock block : result.plan().blocks()) {
            // Nothing can be sewn along a line that never gets 0.4 mm from its end, so the next one holds the thread.
            List<List<Point>> lines = lines(block);
            lines.stream().filter(FinishProperties::reaches).findFirst()
                    .ifPresent(line -> assertThat(holds(line)).as("start of " + block).isTrue());
            lines.reversed().stream().map(List::reversed).filter(FinishProperties::reaches).findFirst()
                    .ifPresent(line -> assertThat(holds(line)).as("end of " + block).isTrue());
        }
    }

    /** The needle points of a block, apart where it jumps far enough for a person to snip the thread. */
    private static List<List<Point>> lines(StitchBlock block) {
        List<List<Point>> lines = new ArrayList<>();
        List<Point> line = new ArrayList<>();
        At needle = null;
        double jumped = 0;
        for (Command command : block.commands()) {
            if (command instanceof Command.Jump(Point to)) {
                jumped += needle == null ? 0 : needle.to(At.of(to));
                needle = At.of(to);
            } else if (command instanceof Command.Stitch(Point to)) {
                if (jumped > 10 && !line.isEmpty()) {
                    lines.add(line);
                    line = new ArrayList<>();
                }
                line.add(to);
                needle = At.of(to);
                jumped = 0;
            }
        }
        lines.add(line);
        return lines;
    }

    private static boolean reaches(List<Point> points) {
        if (points.isEmpty()) {
            return false;
        }
        At end = At.of(points.getFirst());
        return points.stream().anyMatch(at -> end.to(At.of(at)) >= 4);
    }

    private static Point point(int x, int y) {
        return new Point(x / 10.0, y / 10.0);
    }

    private static Document layout(Random random, boolean plain) {
        Document document = Document.EMPTY;
        int designs = 1 + random.nextInt(4);
        for (int i = 0; i < designs; i++) {
            Transform transform = random.nextBoolean() ? Transform.IDENTITY : new Transform(
                    (random.nextInt(201) - 100) * 100, (random.nextInt(201) - 100) * 100,
                    random.nextBoolean() ? 0 : new int[] {90_000, 180_000, 17_000}[random.nextInt(3)],
                    random.nextBoolean(), plain || random.nextBoolean() ? 1 : 0.8 + random.nextInt(5) / 10.0);
            if (i > 0 && !plain && random.nextInt(4) == 0) {
                // A second copy on the very same place.
                document = document.copy(document.objects().getLast().id());
            } else {
                document = document.add(PlanChainTest.file("d" + i + ".pes"),
                        plain ? walks(random) : anything(random), transform);
            }
        }
        List<Correction> fixes = new ArrayList<>();
        if (random.nextInt(3) == 0) {
            fixes.add(new Correction.JoinSameThread());
        }
        if (!plain) {
            if (random.nextInt(4) == 0) {
                fixes.add(new Correction.SplitLongStitches());
            }
            if (random.nextInt(4) == 0) {
                fixes.add(new Correction.MergeShortStitches());
            }
            if (random.nextInt(4) == 0) {
                fixes.add(new Correction.RemoveEmptyParts());
            }
            if (random.nextInt(5) == 0) {
                fixes.add(new Correction.FitInField(100, 100, true));
            }
        }
        return document.withFixes(fixes).withFewerThreadChanges(random.nextInt(3) == 0);
    }

    /** The pairs of stitches that follow each other in a design alone, with whether a thread change is between. */
    private static Set<List<Object>> own(Document document) {
        Set<List<Object>> own = new HashSet<>();
        for (DesignObject object : document.objects()) {
            Document alone = new Document(List.of(object), List.of(), false, document.lastId());
            List<Stitch> stitches = stitches(OptimizeProperties.unfinished(alone).plan());
            own.add(List.of("first", stitches.getFirst().at()));
            own.add(List.of("last", stitches.getLast().at()));
            for (int i = 1; i < stitches.size(); i++) {
                own.add(List.of(stitches.get(i - 1).at(), stitches.get(i).at(),
                        stitches.get(i - 1).block() != stitches.get(i).block()));
            }
        }
        return own;
    }

    @Property(tries = 4000)
    void locksEveryNewEndAndNoOther(@ForAll long seed) throws Exception {
        Document document = layout(new Random(seed), true);
        StitchPlan before = OptimizeProperties.unfinished(document).plan();
        StitchPlan after = PlanChain.run(document).plan();
        Set<List<Object>> own = own(document);
        boolean several = document.objects().size() > 1;

        checkEnds(before, after, own, several);
        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            StitchPlan read = codec.read(ByteBuffer.wrap(codec.write(after, new WriteOptions("x")))).plan();
            assertThat(stitches(read)).extracting(Stitch::at)
                    .containsExactlyElementsOf(stitches(after).stream().map(Stitch::at).toList());
            assertThat(HoopFit.inside(read, MACHINE)).isEqualTo(HoopFit.inside(before, MACHINE));
            List<Stitch> written = stitches(after);
            List<Stitch> back = stitches(read);
            for (int i = 1; i < written.size(); i++) {
                if (written.get(i).trim()) {
                    assertThat(back.get(i).trim()).isTrue();
                }
            }
        }
    }

    /**
     * Takes the stitches of the plan before the finishing one by one out of the finished plan. What is left in between
     * has to be locks, and each new end has to have one.
     */
    private static void checkEnds(StitchPlan before, StitchPlan after, Set<List<Object>> own, boolean several) {
        List<Stitch> old = stitches(before);
        List<Stitch> now = stitches(after);
        int count = old.size();
        boolean[] newEnd = new boolean[count + 1];
        boolean[] threadEnds = new boolean[count + 1];
        for (int i = 0; i <= count; i++) {
            if (i == 0) {
                newEnd[i] = several || !own.contains(List.of("first", old.getFirst().at()));
                threadEnds[i] = true;
            } else if (i == count) {
                newEnd[i] = several || !own.contains(List.of("last", old.getLast().at()));
                threadEnds[i] = true;
            } else {
                Stitch from = old.get(i - 1);
                Stitch next = old.get(i);
                boolean changes = from.block() != next.block();
                newEnd[i] = !own.contains(List.of(from.at(), next.at(), changes));
                threadEnds[i] = changes || next.trim() || next.jumped() && next.way() > 10;
            }
        }
        boolean[] locked = new boolean[count + 1];
        for (int i = 0; i <= count; i++) {
            locked[i] = newEnd[i] && threadEnds[i];
        }

        int at = 0;
        for (int i = 0; i < count; i++) {
            Stitch wanted = old.get(i);
            Stitch got = now.get(at);
            assertThat(got.at()).isEqualTo(wanted.at());
            if (i > 0) {
                boolean cut = locked[i] && wanted.way() > 30;
                Stitch previous = now.get(at - 1);
                assertThat(got.block() != previous.block()).isEqualTo(wanted.block() != old.get(i - 1).block());
                assertThat(got.trim()).isEqualTo(wanted.trim() || cut);
            }
            at++;
            // A lock at the start of the line, and one at its end.
            int locks = (locked[i] ? 1 : 0) + (locked[i + 1] ? 1 : 0);
            for (int lock = 0; lock < locks; lock++) {
                At hole = wanted.at();
                assertThat(now.subList(at, at + 4)).extracting(Stitch::at).satisfies(four -> {
                    assertThat(four.get(1)).isEqualTo(hole);
                    assertThat(four.get(3)).isEqualTo(hole);
                    assertThat(four.get(2)).isEqualTo(four.get(0));
                    assertThat(four.get(0).to(hole)).isBetween(4.0, 7.0);
                });
                at += 4;
            }
        }
        assertThat(at).isEqualTo(now.size());
    }

    @Property(tries = 6000)
    void neverMakesAnythingForTheCheckAndChangesNothingTheSecondTime(@ForAll long seed) throws Exception {
        Document document = layout(new Random(seed), false);
        Stitched unfinished = OptimizeProperties.unfinished(document);
        StitchPlan before = unfinished.plan();
        Stitched finished = PlanChain.run(document);
        StitchPlan after = finished.plan();

        assertThat(new Finish(false).apply(finished, document).plan()).isEqualTo(after);
        assertThat(after.blocks()).hasSameSizeAs(before.blocks());
        assertThat(finished.origins()).isEqualTo(unfinished.origins());
        assertThat(ShortStitches.count(after)).isLessThanOrEqualTo(ShortStitches.count(before));
        assertThat(LongStitches.count(after)).isLessThanOrEqualTo(LongStitches.count(before));
        assertThat(HoopFit.inside(after, MACHINE)).isEqualTo(HoopFit.inside(before, MACHINE));
        assertThat(HoopFit.sewn(after)).isEqualTo(HoopFit.sewn(before));
        assertThat(after.stitchCount()).isEqualTo(before.stitchCount() + 4 * finished.finishing().locks());
        assertOnlyAdded(before, after);
        if (document.objects().size() == 1 && document.fixes().stream().noneMatch(
                fix -> fix instanceof Correction.JoinSameThread || fix instanceof Correction.SplitLongStitches)
                && !document.fewerThreadChanges()) {
            assertThat(after).isEqualTo(before);
        }
        if (before.bounds().isPresent()) {
            for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
                StitchPlan read = codec.read(ByteBuffer.wrap(codec.write(after, new WriteOptions("x")))).plan();
                // A DST file sews a long stitch in several, so only the others come back one by one.
                if (LongStitches.count(after) == 0) {
                    assertThat(stitches(read)).extracting(Stitch::at)
                            .containsExactlyElementsOf(stitches(after).stream().map(Stitch::at).toList());
                }
                // A reader joins jumps, so a design that was outside may come back inside, but never the other way.
                if (HoopFit.inside(before, MACHINE)) {
                    assertThat(HoopFit.inside(read, MACHINE)).isTrue();
                }
            }
        }
    }

    /** Every command of the plan before is still there, in its block and in its order. */
    private static void assertOnlyAdded(StitchPlan before, StitchPlan after) {
        for (int b = 0; b < before.blocks().size(); b++) {
            List<Command> commands = after.blocks().get(b).commands();
            int at = 0;
            for (Command command : before.blocks().get(b).commands()) {
                while (!commands.get(at).equals(command)) {
                    at++;
                }
                at++;
            }
        }
    }
}
