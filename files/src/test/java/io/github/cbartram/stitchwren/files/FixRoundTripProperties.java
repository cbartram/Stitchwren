// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fixes;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

class FixRoundTripProperties {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

    @Property(tries = 3000)
    void aFixedPlanReadsBackFromPesWithoutNewFindings(@ForAll("plans") StitchPlan plan) throws Exception {
        assertNoNewFinding(plan, new PesCodec());
    }

    @Property(tries = 3000)
    void aFixedPlanReadsBackFromDstWithoutNewFindings(@ForAll("plans") StitchPlan plan) throws Exception {
        assertNoNewFinding(plan, new DstCodec());
    }

    /** DST drops a jump that goes nowhere, so the short stitches around it are one line when the file is read. */
    @Example
    void aJumpThatGoesNowhereSurvivesBothFormats() throws Exception {
        List<Command> commands = new ArrayList<>();
        for (double x : new double[] {0, 1, 2, 3, 4, 5, 5.2, 5.0}) {
            commands.add(new Command.Stitch(new Point(x, 0)));
        }
        commands.add(new Command.Jump(new Point(5, 0)));
        for (double x : new double[] {5.0, 5.2, 5.0, 6, 7, 8, 9, 10, 11, 12}) {
            commands.add(new Command.Stitch(new Point(x, 0)));
        }
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "", "", ""), commands)));

        assertThat(codes(plan)).containsExactly("SHORT_STITCH");
        assertNoNewFinding(plan, new PesCodec());
        assertNoNewFinding(plan, new DstCodec());
    }

    private static void assertNoNewFinding(StitchPlan plan, DesignCodec codec) throws Exception {
        StitchPlan fixed = Fixes.applyAll(plan, p -> PlanValidator.validate(p, MACHINE)).plan();
        if (fixed.bounds().isEmpty()) {
            return;
        }

        StitchPlan read = codec.read(ByteBuffer.wrap(codec.write(fixed, new WriteOptions("Test")))).plan();

        assertThat(codes(read)).isSubsetOf(codes(fixed));
    }

    private static Set<String> codes(StitchPlan plan) {
        return PlanValidator.validate(plan, MACHINE).stream().map(Finding::code).collect(Collectors.toSet());
    }

    /** Lines of stitches with tiny, normal and long steps, placed inside, beside and beyond the hoop. */
    @Provide
    Arbitrary<StitchPlan> plans() {
        Arbitrary<Integer> step = Arbitraries.frequencyOf(Tuple.of(6, Arbitraries.integers().between(-3, 3)),
                Tuple.of(3, Arbitraries.integers().between(-40, 40)),
                Tuple.of(1, Arbitraries.integers().between(-300, 300)));
        Arbitrary<int[]> move = Combinators.combine(Arbitraries.frequency(Tuple.of(12, 0), Tuple.of(2, 1),
                Tuple.of(1, 2), Tuple.of(1, 3), Tuple.of(1, 4)), step, step).as((kind, x, y) -> new int[] {kind, x, y});
        Arbitrary<List<int[]>> moves = move.list().ofMaxSize(30);
        Arbitrary<Integer> thread = Arbitraries.of(0, 0xFF0000);
        Arbitrary<List<Object[]>> blocks = Combinators.combine(thread, moves)
                .as((rgb, list) -> new Object[] {rgb, list}).list().ofMinSize(1).ofMaxSize(4);
        Arbitrary<Integer> start = Arbitraries.integers().between(-700, 700);
        return Combinators.combine(blocks, start, start).as(FixRoundTripProperties::plan);
    }

    @SuppressWarnings("unchecked")
    private static StitchPlan plan(List<Object[]> blocks, int startX, int startY) {
        int x = startX;
        int y = startY;
        List<StitchBlock> result = new ArrayList<>();
        for (Object[] block : blocks) {
            List<Command> commands = new ArrayList<>();
            for (int[] move : (List<int[]>) block[1]) {
                if (move[0] == 2) {
                    commands.add(new Command.Trim());
                    continue;
                }
                if (move[0] >= 3) {
                    Point here = new Point(x / 10.0, y / 10.0);
                    if (move[0] == 4) {
                        commands.add(new Command.Jump(new Point((x + move[1]) / 10.0, (y + move[2]) / 10.0)));
                    }
                    commands.add(new Command.Jump(here));
                    continue;
                }
                x += move[1];
                y += move[2];
                Point to = new Point(x / 10.0, y / 10.0);
                commands.add(move[0] == 0 ? new Command.Stitch(to) : new Command.Jump(to));
            }
            result.add(new StitchBlock(new ThreadColor((int) block[0], "", "", ""), commands));
        }
        return new StitchPlan(result);
    }
}
