// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PlanValidatorTest {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

    @Test
    void acceptsAGoodDesign() {
        assertThat(codes(stitch(0, 0), stitch(3, 0))).isEmpty();
    }

    @Test
    void refusesADesignWithoutStitches() {
        assertThat(codes(new Command.Jump(new Point(1, 1)))).containsExactly("EMPTY");
        assertThat(PlanValidator.validate(new StitchPlan(List.of()), MACHINE)).hasSize(1);
    }

    @Test
    void theWholeFieldIsAllowedAfterRounding() {
        assertThat(codes(jump(-50, -50), stitch(-50, -50), jump(50, 50), stitch(50.04, 50.04))).isEmpty();
        assertThat(codes(jump(-50, 0), stitch(-50, 0), jump(50, 0), stitch(50.06, 0))).containsExactly("OUTSIDE_FIELD");
        assertThat(codes(jump(0, -50), stitch(0, -50.06), jump(0, 50), stitch(0, 50))).containsExactly("OUTSIDE_FIELD");
    }

    @Test
    void refusesASmallDesignInTheWrongPlace() {
        assertThat(PlanValidator.validate(plan(jump(45, 0), stitch(45, 0), stitch(51, 0)), MACHINE)).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("too far from the center"));
    }

    @Test
    void refusesMoreStitchesThanTheMachineTakes() {
        Command[] commands = IntStream.range(0, MACHINE.maxStitches() + 1).mapToObj(i -> stitch(i % 2, 0))
                .toArray(Command[]::new);

        assertThat(codes(commands)).containsExactly("TOO_MANY_STITCHES");
        assertThat(PlanValidator.validate(plan(commands), MACHINE).getFirst().message())
                .contains("takes at most", "fewer stitches", "split");
        commands[0] = new Command.Trim();
        assertThat(codes(commands)).isEmpty();
    }

    @Test
    void warnsAboutLongStitchesButNotAboutLongJumps() {
        assertThat(PlanValidator.validate(plan(stitch(0, 0), stitch(12.2, 0)), MACHINE))
                .extracting(Finding::code, Finding::severity)
                .containsExactly(tuple("LONG_STITCH", Severity.WARNING));
        assertThat(codes(stitch(0, 0), stitch(12.1, 0), jump(40, 0), stitch(40, 0))).isEmpty();
    }

    @Test
    void refusesJumpsOutOfTheField() {
        assertThat(codes(stitch(0, 0), jump(50, 50), jump(0, 0), stitch(1, 0))).isEmpty();
        assertThat(codes(stitch(0, 0), jump(0, 90), jump(0, 0), stitch(1, 0))).containsExactly("OUTSIDE_FIELD");
        assertThat(codes(stitch(0, 0), stitch(1, 0), jump(-51, 0))).containsExactly("OUTSIDE_FIELD");
    }

    @Test
    void measuresLongStitchesFromWhereAJumpLanded() {
        assertThat(codes(jump(-20, 0), stitch(20, 0))).containsExactly("LONG_STITCH");
        assertThat(codes(stitch(0, 0), new Command.Trim(), stitch(20, 0))).containsExactly("LONG_STITCH");
    }

    @Test
    void warnsAboutThreadChangesThatSewNothing() {
        StitchBlock sewn = plan(stitch(0, 0), stitch(1, 0)).blocks().getFirst();
        StitchBlock empty = plan(jump(5, 5)).blocks().getFirst();

        assertThat(PlanValidator.validate(new StitchPlan(List.of(sewn, empty)), MACHINE))
                .extracting(Finding::code).containsExactly("EMPTY_BLOCK");
    }

    private static List<String> codes(Command... commands) {
        return PlanValidator.validate(plan(commands), MACHINE).stream().map(Finding::code).toList();
    }

    private static StitchPlan plan(Command... commands) {
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), List.of(commands))));
    }

    private static Command stitch(double x, double y) {
        return new Command.Stitch(new Point(x, y));
    }

    private static Command jump(double x, double y) {
        return new Command.Jump(new Point(x, y));
    }
}
