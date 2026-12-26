// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.estimate;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class SewingTimeTest {
    private static final MachineProfile MACHINE = new MachineProfile("test", "Test", 100, 100, 100_000, 400, 1,
            Pattern.compile("[a-z]+"), List.of("pes"));

    private static StitchBlock block(int stitches) {
        Command stitch = new Command.Stitch(new Point(0, 0));
        return new StitchBlock(new ThreadColor(0, "Black", "", ""), Collections.nCopies(stitches, stitch));
    }

    private static Duration estimate(StitchBlock... blocks) {
        return SewingTime.estimate(new StitchPlan(List.of(blocks)), MACHINE);
    }

    @Test
    void anEmptyDesignTakesNoTime() {
        assertThat(estimate()).isZero();
    }

    @Test
    void oneStitchTakesItsShareOfAMinute() {
        assertThat(estimate(block(1))).isEqualTo(Duration.ofMillis(150));
    }

    @Test
    void oneColorIsStitchesDividedBySpeed() {
        assertThat(estimate(block(2_000))).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void eachThreadChangeAddsItsTime() {
        assertThat(estimate(block(400), block(400), block(400)))
                .isEqualTo(Duration.ofMinutes(3).plus(StartingValues.THREAD_CHANGE.multipliedBy(2)));
    }

    @Test
    void manyStitchesTakeHours() {
        assertThat(estimate(block(100_000))).isEqualTo(Duration.ofMinutes(250));
    }
}
