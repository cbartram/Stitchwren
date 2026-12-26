// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import static io.github.cbartram.stitchwren.engine.rules.TestPlans.MACHINE;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fixes;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

class FixProperties {
    /**
     * Shrinking a design makes every stitch shorter, so some can become short. Rounding the new positions can also
     * leave a stitch of just 12.1 mm a hair over. Both are warnings with a fix of their own.
     */
    private static final Set<String> AFTER_SHRINKING = Set.of("SHORT_STITCH", "LONG_STITCH");

    @Property(tries = 3000)
    void aFixRemovesItsFindingAndAddsNoOther(@ForAll("plans") StitchPlan plan) {
        List<Finding> before = PlanValidator.validate(plan, MACHINE);
        for (Finding finding : before) {
            if (finding.fix().isEmpty()) {
                continue;
            }
            StitchPlan fixed = finding.fix().get().apply(plan);
            Set<String> after = codes(PlanValidator.validate(fixed, MACHINE));

            assertThat(after).doesNotContain(finding.code());
            Set<String> added = after.stream().filter(code -> !codes(before).contains(code))
                    .collect(Collectors.toSet());
            if (finding.fix().get().label().startsWith("Shrink")) {
                assertThat(AFTER_SHRINKING).containsAll(added);
            } else {
                assertThat(added).isEmpty();
            }
        }
    }

    @Property(tries = 2000)
    void fixesKeepTrimsThreadsAndTheOrderOfSewing(@ForAll("plans") StitchPlan plan) {
        for (Finding finding : PlanValidator.validate(plan, MACHINE)) {
            if (finding.fix().isEmpty()) {
                continue;
            }
            StitchPlan fixed = finding.fix().get().apply(plan);

            assertThat(trims(fixed)).isEqualTo(trims(plan));
            assertThat(threads(fixed)).isEqualTo(threads(plan));
            if (finding.code().equals("LONG_STITCH")) {
                assertThat(needlePoints(fixed)).containsSubsequence(needlePoints(plan));
            } else if (finding.code().equals("SHORT_STITCH")) {
                assertThat(needlePoints(plan)).containsSubsequence(needlePoints(fixed));
                assertThat(needlePoints(plan)).allSatisfy(point -> assertThat(needlePoints(fixed))
                        .anyMatch(kept -> kept.distanceTo(point) < StartingValues.SHORT_STITCH_MM + 0.1));
            } else if (finding.code().equals("EMPTY_BLOCK")) {
                assertThat(needlePoints(fixed)).isEqualTo(needlePoints(plan));
            }
        }
    }

    @Property(tries = 2000)
    void applyingEveryFixLeavesNothingThatCanStillBeFixed(@ForAll("plans") StitchPlan plan) {
        Fixes.Result result = Fixes.applyAll(plan, p -> PlanValidator.validate(p, MACHINE));

        List<Finding> left = PlanValidator.validate(result.plan(), MACHINE);

        assertThat(left).noneMatch(finding -> finding.fix().isPresent());
        assertThat(codes(left.stream().filter(finding -> finding.severity() == Severity.ERROR).toList()))
                .isSubsetOf(codes(PlanValidator.validate(plan, MACHINE)));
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
        return Combinators.combine(blocks, start, start).as(FixProperties::plan);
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

    private static Set<String> codes(List<Finding> findings) {
        return findings.stream().map(Finding::code).collect(Collectors.toSet());
    }

    private static long trims(StitchPlan plan) {
        return plan.blocks().stream().flatMap(block -> block.commands().stream())
                .filter(Command.Trim.class::isInstance).count();
    }

    /** The threads of the blocks that sew, in order. */
    private static List<ThreadColor> threads(StitchPlan plan) {
        return plan.blocks().stream().filter(block -> block.stitchCount() > 0).map(StitchBlock::thread).toList();
    }

    private static List<Point> needlePoints(StitchPlan plan) {
        List<Point> points = new ArrayList<>();
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    points.add(to);
                }
            }
        }
        return points;
    }
}
