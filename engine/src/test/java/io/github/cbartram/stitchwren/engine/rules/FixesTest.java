// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import static io.github.cbartram.stitchwren.engine.rules.TestPlans.BLACK;
import static io.github.cbartram.stitchwren.engine.rules.TestPlans.MACHINE;
import static io.github.cbartram.stitchwren.engine.rules.TestPlans.codes;
import static io.github.cbartram.stitchwren.engine.rules.TestPlans.jump;
import static io.github.cbartram.stitchwren.engine.rules.TestPlans.plan;
import static io.github.cbartram.stitchwren.engine.rules.TestPlans.stitch;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fixes;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class FixesTest {
    @Test
    void centersADesignThatSitsOffTheHoopAndMovesItsJumps() {
        StitchPlan fixed = fixed(plan(jump(45, 10), stitch(45, 10), stitch(55, 10)), "OUTSIDE_FIELD");

        assertThat(commands(fixed)).containsExactly(jump(-5, 0), stitch(-5, 0), stitch(5, 0));
    }

    @Test
    void centersOnTheJumpsTooWhenTheStitchesAloneAreNotEnough() {
        StitchPlan fixed = fixed(plan(jump(-60, 0), jump(0, 0), stitch(0, 0), stitch(10, 0)), "OUTSIDE_FIELD");

        assertThat(commands(fixed)).containsExactly(jump(-35, 0), jump(25, 0), stitch(25, 0), stitch(35, 0));
    }

    @Test
    void jumpsToAFirstStitchThatMovesAwayFromTheCenter() {
        StitchPlan plan = plan(stitch(0, 0), stitch(12, 0), stitch(24, 0), stitch(36, 0), stitch(48, 0),
                stitch(60, 0));

        StitchPlan fixed = fixed(plan, "OUTSIDE_FIELD");

        assertThat(commands(fixed)).startsWith(jump(-30, 0), stitch(-30, 0));
        assertThat(PlanValidator.validate(fixed, MACHINE)).isEmpty();
    }

    @Test
    void shrinksADesignThatIsALittleTooBigAndSaysThatItGetsDenser() {
        StitchPlan plan = plan(jump(-52, 0), stitch(-52, 0), stitch(-42, 0), jump(52, 0), stitch(52, 0));

        Finding finding = find(plan, "OUTSIDE_FIELD");

        assertThat(finding.message()).contains("about 4 %", "denser");
        assertThat(finding.fix().orElseThrow().label()).isEqualTo("Shrink it to fit");
        assertThat(finding.fix().orElseThrow().apply(plan).bounds().orElseThrow().width()).isEqualTo(100);
    }

    @Test
    void offersNothingWhenTheDesignIsFarTooBig() {
        Finding finding = find(plan(jump(-60, 0), stitch(-60, 0), stitch(60, 0)), "OUTSIDE_FIELD");

        assertThat(finding.fix()).isEmpty();
        assertThat(finding.message()).contains("shrinking it by up to 10 %", "can't be sewn");
    }

    @Test
    void splitsALongStitchOnItsLine() {
        StitchPlan fixed = fixed(plan(stitch(0, 0), stitch(30, 0), stitch(30, 1)), "LONG_STITCH");

        assertThat(commands(fixed)).containsExactly(stitch(0, 0), stitch(10, 0), stitch(20, 0), stitch(30, 0),
                stitch(30, 1));
    }

    @Test
    void splitsFinerWhenRoundingWouldLeaveAPartTooLong() {
        StitchPlan fixed = fixed(plan(stitch(0, 0), stitch(17.1, 17.1)), "LONG_STITCH");

        assertThat(commands(fixed)).hasSize(4).last().isEqualTo(stitch(17.1, 17.1));
        assertThat(LongStitches.count(fixed)).isZero();
    }

    @Test
    void makesALongMoveAfterAJumpIntoAJump() {
        StitchPlan fixed = fixed(plan(jump(-20, 0), stitch(20, 0), stitch(21, 0)), "LONG_STITCH");

        assertThat(commands(fixed)).containsExactly(jump(-20, 0), jump(20, 0), stitch(20, 0), stitch(21, 0));
    }

    @Test
    void offersNoSplitThatWouldPassTheStitchLimit() {
        StitchPlan plan = plan(IntStream.range(0, 60_000).mapToObj(i -> stitch(i % 2 == 0 ? -10 : 10, 0))
                .toArray(Command[]::new));

        assertThat(find(plan, "LONG_STITCH").fix()).isEmpty();
    }

    @Test
    void mergesShortStitchesAndKeepsTheOutline() {
        List<Command> commands = new ArrayList<>(List.of(stitch(0, 0), stitch(2, 0)));
        for (int i = 1; i <= 20; i++) {
            commands.add(stitch(2 + i * 0.1, 0));
        }
        commands.add(stitch(6, 0));

        StitchPlan fixed = fixed(plan(commands.toArray(Command[]::new)), "SHORT_STITCH");

        assertThat(commands(fixed)).containsExactly(stitch(0, 0), stitch(2, 0), stitch(2.3, 0), stitch(2.6, 0),
                stitch(2.9, 0), stitch(3.2, 0), stitch(3.5, 0), stitch(3.8, 0), stitch(4, 0), stitch(6, 0));
    }

    @Test
    void countsOnlySeveralShortStitchesInARow() {
        assertThat(codes(stitch(0, 0), stitch(2, 0), stitch(2.2, 0), stitch(2.4, 0), stitch(5, 0))).isEmpty();
        assertThat(codes(stitch(0, 0), stitch(2, 0), stitch(2.3, 0), stitch(2.6, 0), stitch(2.9, 0), stitch(5, 0)))
                .isEmpty();
        assertThat(codes(stitch(0, 0), stitch(2, 0), stitch(2.2, 0), stitch(2.4, 0), stitch(2.6, 0), stitch(5, 0)))
                .containsExactly("SHORT_STITCH");
    }

    @Test
    void leavesLockStitchesAlone() {
        Command[] longLocks = {jump(0, 0), stitch(0, 0), stitch(0.6, 0), stitch(1.2, 0), stitch(0.6, 0), stitch(0, 0),
            stitch(8, 0), stitch(8.6, 0), stitch(9.2, 0), stitch(8.6, 0), stitch(8, 0)};
        Command[] tinyLocks = {jump(0, 0), stitch(0, 0), stitch(0.2, 0), stitch(0, 0), stitch(0.2, 0), stitch(0, 0),
            stitch(5, 0), stitch(10, 0), stitch(9.8, 0), stitch(10, 0), stitch(9.8, 0), stitch(10, 0),
            new Command.Trim()};

        assertThat(codes(longLocks)).isEmpty();
        assertThat(codes(tinyLocks)).isEmpty();
    }

    @Test
    void removesBlocksThatSewNothingButKeepsTheirMoves() {
        ThreadColor red = new ThreadColor(0xFF0000, "Red", "", "");
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(BLACK, List.of(stitch(0, 0))),
                new StitchBlock(red, List.of(new Command.Trim(), jump(5, 5))),
                new StitchBlock(BLACK, List.of(stitch(6, 5))), new StitchBlock(red, List.of(jump(1, 1)))));

        StitchPlan fixed = fixed(plan, "EMPTY_BLOCK");

        assertThat(fixed.blocks()).containsExactly(new StitchBlock(BLACK, List.of(stitch(0, 0))),
                new StitchBlock(BLACK, List.of(new Command.Trim(), jump(5, 5), stitch(6, 5), jump(1, 1))));
    }

    @Test
    void joinsOnlyNeighborsWithTheSameThread() {
        ThreadColor sameColor = new ThreadColor(0, "Black", "Other", "1");
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(BLACK, List.of(stitch(0, 0))),
                new StitchBlock(BLACK, List.of(stitch(1, 0), new Command.Trim())),
                new StitchBlock(BLACK, List.of(stitch(2, 0))), new StitchBlock(sameColor, List.of(stitch(3, 0))),
                new StitchBlock(BLACK, List.of(stitch(4, 0)))));

        StitchPlan merged = ThreadBlocks.mergeNeighbors(plan);

        assertThat(merged.blocks()).containsExactly(
                new StitchBlock(BLACK, List.of(stitch(0, 0), new Command.Trim(), stitch(1, 0), new Command.Trim(),
                        stitch(2, 0))),
                new StitchBlock(sameColor, List.of(stitch(3, 0))), new StitchBlock(BLACK, List.of(stitch(4, 0))));
    }

    @Test
    void cutsTheThreadBeforeAnyMoveWhenJoiningBlocks() {
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(BLACK, List.of(stitch(0, 0), jump(20, 0))),
                new StitchBlock(BLACK, List.of(jump(40, 0))), new StitchBlock(BLACK, List.of(stitch(40, 0)))));

        assertThat(commands(ThreadBlocks.mergeNeighbors(plan))).containsExactly(stitch(0, 0), new Command.Trim(),
                jump(20, 0), jump(40, 0), stitch(40, 0));
    }

    @Test
    void aJumpThatGoesNowhereDoesNotBreakALine() {
        Command[] commands = {stitch(0, 0), stitch(2, 0), stitch(2.2, 0), stitch(2.0, 0), jump(2, 0), stitch(2.2, 0),
            stitch(2.0, 0), stitch(5, 0)};
        Command[] thereAndBack = {stitch(0, 0), stitch(2, 0), stitch(2.2, 0), jump(9, 9), jump(2.2, 0),
            stitch(2.0, 0), stitch(2.2, 0), stitch(2.0, 0), stitch(5, 0)};

        assertThat(codes(commands)).containsExactly("SHORT_STITCH");
        assertThat(codes(thereAndBack)).containsExactly("SHORT_STITCH");
        assertThat(codes(fixed(plan(commands), "SHORT_STITCH").blocks().getFirst().commands()
                .toArray(Command[]::new))).isEmpty();
    }

    @Test
    void usesTheSingularForOne() {
        StitchPlan plan = new StitchPlan(List.of(plan(stitch(0, 0), stitch(20, 0)).blocks().getFirst(),
                plan(jump(0, 0)).blocks().getFirst()));

        assertThat(PlanValidator.validate(plan, MACHINE)).extracting(Finding::message)
                .anyMatch(message -> message.startsWith("1 stitch is longer"))
                .anyMatch(message -> message.startsWith("1 thread color sews nothing"));
    }

    @Test
    void saysWhatEachFixDid() {
        assertThat(outcomes(plan(jump(45, 0), stitch(45, 0), stitch(55, 0))))
                .containsExactly("Moved the design 50.0 mm left.");
        assertThat(outcomes(plan(jump(-52, 0), stitch(-52, 0), stitch(-42, 0), jump(52, 0), stitch(52, 0))))
                .first().asString().startsWith("Shrunk the design by 3.8 %, to 100.0 x 0.0 mm.")
                .contains("denser");
        assertThat(outcomes(plan(stitch(0, 0), stitch(20, 0))))
                .containsExactly("Split 1 long stitch, which adds 1 stitch.");
        assertThat(outcomes(plan(jump(-20, 0), stitch(20, 0))))
                .containsExactly("Turned 1 long move that sewed no line into a jump.");
        assertThat(outcomes(plan(stitch(0, 0), stitch(2, 0), stitch(2.1, 0), stitch(2.2, 0), stitch(2.3, 0),
                stitch(5, 0)))).containsExactly("Merged 3 short stitches, which takes 2 stitches out.");
        assertThat(outcomes(new StitchPlan(List.of(plan(stitch(0, 0)).blocks().getFirst(),
                plan(jump(0, 0)).blocks().getFirst()))))
                .containsExactly("Removed 1 thread color that sewed nothing.");
    }

    @Test
    void previewsInTheFutureAndInTheAskedUnit() {
        LengthText inches = new LengthText() {
            @Override
            public String stitch(double lengthMm) {
                return "~" + Math.round(lengthMm / 25.4) + " in";
            }

            @Override
            public String size(double widthMm, double heightMm) {
                return stitch(widthMm) + " × " + stitch(heightMm);
            }

            @Override
            public String field(double widthMm, double heightMm) {
                return size(widthMm, heightMm);
            }
        };
        StitchPlan off = plan(jump(-52, 0), stitch(-52, 0), stitch(-42, 0), jump(52, 0), stitch(52, 0));
        StitchPlan longStitch = plan(stitch(0, 0), stitch(20, 0));

        assertThat(Fixes.preview("OUTSIDE_FIELD", off, fixed(off, "OUTSIDE_FIELD"), inches))
                .startsWith("This will shrink the design by 3.8 %, to ~4 in × ~0 in.")
                .contains("will be denser");
        assertThat(Fixes.preview("LONG_STITCH", longStitch, fixed(longStitch, "LONG_STITCH"), inches))
                .isEqualTo("This will split 1 long stitch, which will add 1 stitch.");
    }

    private static List<String> outcomes(StitchPlan plan) {
        return Fixes.applyAll(plan, p -> PlanValidator.validate(p, MACHINE)).applied().stream()
                .map(Fixes.Applied::outcome).toList();
    }

    @Test
    void appliesEveryFixAndEnds() {
        StitchPlan plan = plan(stitch(0, 0), stitch(30, 0), stitch(60, 0), stitch(90, 0), stitch(104, 0),
                jump(0, 0));

        Fixes.Result result = Fixes.applyAll(plan, p -> PlanValidator.validate(p, MACHINE));

        assertThat(result.applied()).extracting(applied -> applied.finding().code())
                .containsExactly("OUTSIDE_FIELD", "LONG_STITCH");
        assertThat(PlanValidator.validate(result.plan(), MACHINE)).isEmpty();
        assertThat(result.plan().bounds().orElseThrow().width()).isEqualTo(100);
        assertThat(result.plan().blocks().getFirst().commands()).last()
                .isInstanceOfSatisfying(Command.Jump.class,
                        last -> assertThat(last.to().distanceTo(new Point(-50, 0))).isLessThan(0.01));
    }

    private static Finding find(StitchPlan plan, String code) {
        return PlanValidator.validate(plan, MACHINE).stream().filter(finding -> finding.code().equals(code))
                .findFirst().orElseThrow();
    }

    private static StitchPlan fixed(StitchPlan plan, String code) {
        return find(plan, code).fix().orElseThrow().apply(plan);
    }

    private static List<Command> commands(StitchPlan plan) {
        return plan.blocks().getFirst().commands();
    }
}
