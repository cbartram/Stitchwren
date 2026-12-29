// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.rules.ShortStitches;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Lumps of many stitches, tie offs and locks in all orders. The check has to say of a design alone what the rule of
 * version 0.4.1 says, which is written down again here, and a layout may get nothing from the finishing.
 */
class LumpProperties {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

    /** The count of short stitches as version 0.4.1 has it, in units of 0.1 mm. */
    private static int old(StitchPlan plan) {
        int count = 0;
        for (StitchBlock block : plan.blocks()) {
            List<long[]> line = new ArrayList<>();
            long[] needle = null;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        long[] at = {Math.round(to.x() * 10), Math.round(to.y() * 10)};
                        if (!line.isEmpty() && length(needle, line.getLast()) != 0) {
                            count += crowded(line);
                            line.clear();
                        }
                        line.add(at);
                        needle = at;
                    }
                    case Command.Jump(Point to) ->
                            needle = new long[] {Math.round(to.x() * 10), Math.round(to.y() * 10)};
                    case Command.Trim _ -> {
                        count += crowded(line);
                        line.clear();
                    }
                }
            }
            count += crowded(line);
        }
        return count;
    }

    private static double length(long[] one, long[] other) {
        return Math.hypot(other[0] - one[0], other[1] - one[1]);
    }

    private static int crowded(List<long[]> line) {
        double total = 0;
        for (int i = 1; i < line.size(); i++) {
            total += length(line.get(i - 1), line.get(i));
        }
        BitSet crowded = new BitSet();
        double sewn = 0;
        int run = 0;
        for (int i = 1; i < line.size(); i++) {
            double length = length(line.get(i - 1), line.get(i));
            boolean tiesOff = sewn < 15 || total - sewn - length < 15;
            sewn += length;
            run = length < 3 && !tiesOff ? run + 1 : 0;
            if (run == 3) {
                crowded.set(i - 2, i + 1);
            } else if (run > 3) {
                crowded.set(i);
            }
        }
        return crowded.cardinality();
    }

    /**
     * Our own lock pattern, then stitches in its hole, of no length or of 0.1 mm back and forth, then stitches of
     * 2.5 mm.
     */
    @ParameterizedTest
    @CsvSource({"100,0,100", "15,1,15", "30,1,30"})
    void reportsALumpBehindALock(int stitches, int way, int reported) {
        List<Command> commands = new ArrayList<>();
        for (int x : new int[] {0, 6, 0, 6, 0}) {
            commands.add(stitch(x));
        }
        for (int i = 1; i <= stitches; i++) {
            commands.add(stitch(i % 2 * way));
        }
        for (int i = 1; i <= 4; i++) {
            commands.add(stitch(25 * i));
        }
        StitchPlan plan = plan(new StitchBlock(RandomParts.THREADS.getFirst(), commands));

        assertThat(ShortStitches.count(plan)).isEqualTo(old(plan)).isEqualTo(reported);
    }

    /** A lock of tiny stitches that begins within the reach of a tie off and goes on past it. */
    @org.junit.jupiter.api.Test
    void mergingLeavesALockOfTheFileAsItIs() {
        List<Command> commands = new ArrayList<>();
        for (int x = 0; x <= 14; x += 7) {
            commands.add(stitch(x));
        }
        List<Command> lock = List.of(stitch(16), stitch(14), stitch(16), stitch(14));
        commands.addAll(lock);
        for (int i = 1; i <= 4; i++) {
            commands.add(stitch(14 + 25 * i));
        }
        List<Command> reversed = new ArrayList<>(commands.reversed());

        for (List<Command> each : List.of(commands, reversed)) {
            StitchPlan plan = plan(new StitchBlock(RandomParts.THREADS.getFirst(), each));

            assertThat(ShortStitches.merge(plan)).isEqualTo(plan);
            assertThat(PlanValidator.validate(plan, MACHINE))
                    .allSatisfy(finding -> assertThat(finding.fix()).isEmpty());
        }
    }

    @Property(tries = 20000)
    void aDesignAloneGetsWhatTheOldRuleSays(@ForAll long seed) {
        Random random = new Random(seed);
        StitchPlan design = design(random);
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), design);

        StitchPlan plan = PlanChain.run(document).plan();

        assertThat(plan).isEqualTo(design);
        assertThat(ShortStitches.count(plan)).isEqualTo(old(design));
    }

    @Property(tries = 20000)
    void aLayoutGetsNoFindingThatNoneOfItsDesignsHas(@ForAll long seed) {
        Random random = new Random(seed);
        Document document = Document.EMPTY;
        Set<String> alone = new HashSet<>();
        int stitches = 0;
        int designs = 2 + random.nextInt(2);
        for (int i = 0; i < designs; i++) {
            StitchPlan design = design(random);
            document = document.add(PlanChainTest.file("d" + i + ".pes"), design);
            PlanValidator.validate(design, MACHINE).forEach(finding -> alone.add(finding.code()));
            stitches += old(design);
        }
        if (random.nextBoolean()) {
            document = document.withFixes(List.of(new Correction.JoinSameThread()));
        }
        document = document.withFewerThreadChanges(random.nextBoolean());

        StitchPlan plan = PlanChain.run(document).plan();

        assertThat(PlanValidator.validate(plan, MACHINE)).extracting(Finding::code).isSubsetOf(alone);
        assertThat(ShortStitches.count(plan)).isLessThanOrEqualTo(stitches);
    }

    /** Parts made of lumps, tie offs, locks, sewing and tiny jumps in any order, in one of two threads. */
    private static StitchPlan design(Random random) {
        List<StitchBlock> blocks = new ArrayList<>();
        int parts = 1 + random.nextInt(3);
        for (int p = 0; p < parts; p++) {
            List<Command> commands = new ArrayList<>();
            int x = random.nextInt(300) - 150;
            commands.add(new Command.Jump(new Point(x / 10.0, 0)));
            commands.add(stitch(x));
            int pieces = 1 + random.nextInt(6);
            for (int piece = 0; piece < pieces; piece++) {
                int kind = random.nextInt(6);
                if (kind == 0) {
                    int way = random.nextInt(3);
                    int count = 1 + random.nextInt(random.nextBoolean() ? 6 : 40);
                    for (int i = 1; i <= count; i++) {
                        commands.add(stitch(x + i % 2 * way));
                    }
                    x += count % 2 * way;
                } else if (kind == 1 || kind == 2) {
                    int size = kind == 1 ? 1 + random.nextInt(2) : 3 + random.nextInt(10);
                    for (int i = 1; i <= 4; i++) {
                        commands.add(stitch(x + i % 2 * size));
                    }
                } else if (kind == 3) {
                    commands.add(new Command.Jump(new Point((x + random.nextInt(8)) / 10.0, 0)));
                } else {
                    int step = random.nextBoolean() ? 1 + random.nextInt(3) : 5 + random.nextInt(30);
                    int count = 1 + random.nextInt(8);
                    for (int i = 0; i < count; i++) {
                        x += step;
                        commands.add(stitch(x));
                    }
                }
            }
            blocks.add(new StitchBlock(RandomParts.THREADS.get(random.nextInt(2)), commands));
        }
        return new StitchPlan(blocks);
    }

    private static StitchPlan plan(StitchBlock block) {
        return new StitchPlan(List.of(block));
    }

    private static Command stitch(int x) {
        return new Command.Stitch(new Point(x / 10.0, 0));
    }
}
