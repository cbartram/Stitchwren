// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SewOrderTest {
    static final ThreadColor RED = new ThreadColor(0xC03020, "Red", "", "");
    static final ThreadColor BLUE = new ThreadColor(0x2050B0, "Blue", "", "");

    static StitchBlock block(ThreadColor thread, int stitches) {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < stitches; i++) {
            commands.add(new Command.Stitch(new Point(i, 0)));
        }
        commands.add(new Command.Trim());
        return new StitchBlock(thread, commands);
    }

    /** Parts of 10, 20, 30 and 40 stitches. The second and third have the same thread. */
    static StitchPlan plan() {
        return new StitchPlan(List.of(block(RED, 10), block(BLUE, 20), block(BLUE, 30), block(RED, 40)));
    }

    private final SewOrder order = new SewOrder(plan());

    @Test
    void aPartIsTheOneOfTheLastSewnStitch() {
        assertThat(order.stitches()).isEqualTo(100);
        assertThat(List.of(order.partAt(0), order.partAt(1), order.partAt(10), order.partAt(11), order.partAt(100)))
                .containsExactly(0, 0, 0, 1, 3);
    }

    @Test
    void theNeedleIsWhereTheLastStitchWentIn() {
        assertThat(order.needle(0)).contains(new Point(0, 0));
        assertThat(order.needle(10)).contains(new Point(9, 0));
        assertThat(order.needle(11)).contains(new Point(0, 0));
    }

    @Test
    void theNextThreadIsNamedWhereItChanges() {
        assertThat(order.changes()).containsExactly(10, 60);
        assertThat(order.nextThread(10)).contains(BLUE);
        assertThat(order.nextThread(60)).contains(RED);
        assertThat(order.nextThread(30)).isEmpty();
        assertThat(order.nextThread(11)).isEmpty();
        assertThat(order.nextThread(100)).isEmpty();
    }

    @Test
    void theEndsOfTheParts() {
        assertThat(order.nextPart(0)).isEqualTo(10);
        assertThat(order.nextPart(10)).isEqualTo(30);
        assertThat(order.nextPart(100)).isEqualTo(100);
        assertThat(order.previousPart(100)).isEqualTo(60);
        assertThat(order.previousPart(11)).isEqualTo(10);
        assertThat(order.previousPart(10)).isZero();
        assertThat(order.previousPart(0)).isZero();
    }

    @Test
    void aPartWithoutStitchesAsksForNoThread() {
        SewOrder same = new SewOrder(new StitchPlan(List.of(block(BLUE, 10), block(RED, 0), block(BLUE, 5))));
        SewOrder other = new SewOrder(new StitchPlan(List.of(block(RED, 10), block(BLUE, 0), block(BLUE, 5))));

        assertThat(same.changes()).isEmpty();
        assertThat(same.nextThread(10)).isEmpty();
        assertThat(other.changes()).containsExactly(10);
        assertThat(other.nextThread(10)).contains(BLUE);
    }

    @Test
    void onlyTheTrimsAndJumpsOfThePartThatIsSewnAreShown() {
        StitchBlock jumping = new StitchBlock(RED, List.of(
                new Command.Stitch(new Point(0, 0)), new Command.Stitch(new Point(1, 0)), new Command.Trim(),
                new Command.Jump(new Point(9, 0)), new Command.Stitch(new Point(9, 0)),
                new Command.Stitch(new Point(10, 0))));
        SewOrder sews = new SewOrder(new StitchPlan(List.of(jumping, block(BLUE, 3))));

        assertThat(sews.jumpsOfPartAt(2, 20)).isEmpty();
        assertThat(sews.jumpsOfPartAt(3, 20))
                .containsExactly(new SewOrder.Jump(2, new Point(1, 0), new Point(9, 0)));
        assertThat(sews.trimsOfPartAt(2, 20)).containsExactly(new SewOrder.Trim(2, new Point(1, 0)));
        assertThat(sews.trimsOfPartAt(4, 20)).extracting(SewOrder.Trim::after).containsExactly(2);
        assertThat(sews.jumpsOfPartAt(5, 20)).isEmpty();
        assertThat(sews.trimsOfPartAt(5, 20)).isEmpty();
    }

    @Test
    void onlyTheLastTrimsAndJumpsAreGiven() {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            commands.add(new Command.Jump(new Point(i, 1)));
            commands.add(new Command.Stitch(new Point(i, 0)));
            commands.add(new Command.Trim());
        }
        SewOrder sews = new SewOrder(new StitchPlan(List.of(new StitchBlock(RED, commands))));

        assertThat(sews.trimsOfPartAt(90, 3)).extracting(SewOrder.Trim::after).containsExactly(88, 89, 90);
        assertThat(sews.jumpsOfPartAt(90, 3)).extracting(SewOrder.Jump::after).containsExactly(87, 88, 89);
        assertThat(sews.jumpsOfPartAt(0, 3)).isEmpty();
    }

    @Test
    void theThreadIsCutAfterEachPart() {
        assertThat(order.trims()).extracting(SewOrder.Trim::after).containsExactly(10, 30, 60, 100);
    }
}
