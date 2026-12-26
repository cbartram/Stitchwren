// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StitchPlanTest {
    private static final ThreadColor RED = new ThreadColor(0xED171F, "Red", "Brother", "5");

    @Test
    void boundsIgnoreJumps() {
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(RED, List.of(
                new Command.Jump(new Point(-40, 90)),
                new Command.Stitch(new Point(-3, 2)),
                new Command.Trim(),
                new Command.Stitch(new Point(4, -5))))));

        assertThat(plan.bounds()).contains(new Bounds(-3, -5, 4, 2));
        assertThat(plan.stitchCount()).isEqualTo(2);
    }

    @Test
    void planWithoutStitchesHasNoBounds() {
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(RED, List.of(new Command.Jump(Point.ORIGIN)))));

        assertThat(plan.bounds()).isEmpty();
        assertThat(new StitchPlan(List.of()).threadChanges()).isZero();
    }

    @Test
    void laterChangesToTheSourceListDoNotReachThePlan() {
        List<Command> commands = new ArrayList<>(List.of(new Command.Stitch(Point.ORIGIN)));
        StitchBlock block = new StitchBlock(RED, commands);
        commands.clear();

        assertThat(block.stitchCount()).isEqualTo(1);
    }

    @Test
    void positionsMustBeFinite() {
        assertThatThrownBy(() -> new Point(Double.NaN, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Point(0, Double.POSITIVE_INFINITY)).isInstanceOf(IllegalArgumentException.class);
    }
}
