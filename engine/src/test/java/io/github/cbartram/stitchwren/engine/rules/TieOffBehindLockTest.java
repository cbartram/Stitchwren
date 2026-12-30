// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * What the check of short stitches says of the stitches behind a lock that nothing marks, as in a file. Lines are
 * written as places along one axis in steps of 0.1 mm, where {@code *} repeats the places before it.
 */
class TieOffBehindLockTest {
    /** Our own lock, with stitches of 0.6 mm, and the sewing that follows a line's end. */
    private static final String LOCK = "0 6 0 6 0 ";
    private static final String SEWING = " 25 50 75 100";

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // Three stitches of 0.2 mm, back and forth and forward, also after 0.5 mm of sewing.
        "2 0 2",
        "2 4 6",
        "5 7 5 7",
        "14 16 14 16",
    })
    void leavesATieOffBehindALockAlone(String behind) {
        for (StitchPlan plan : bothWays(LOCK + behind + SEWING)) {
            assertThat(ShortStitches.count(plan)).isZero();
            assertThat(ShortStitches.merge(plan)).isEqualTo(plan);
            assertThat(PlanValidator.validate(plan, MachineProfiles.load(MachineProfiles.DEFAULT_ID))).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // Lumps of 100 stitches in one hole, of 30 and 15 and 3 stitches of 0.1 mm, and of 3 in one hole.
        "0*100 | 100",
        "1*1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 | 30",
        "1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 | 15",
        "1 0 1 | 3",
        "0*3 | 3",
        // Four stitches of 0.2 mm, and three with a step of 0.1 mm or a lump behind them.
        "2 4 6 8 | 4",
        "2 0 1 | 3",
        "2 0 2 2*100 | 103",
        // Only the first run is a tie off.
        "2 0 2 5 7 5 7 | 3",
        // Further behind the lock than a tie off reaches.
        "15 17 15 17 | 3",
    })
    void reportsALumpBehindALock(String behind, int reported) {
        for (StitchPlan plan : bothWays(LOCK + behind + SEWING)) {
            assertThat(ShortStitches.count(plan)).isEqualTo(reported);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // A lump inside of a lock, and one in front of it.
        "0 6 0 6*100 0 25 50 75 | 99",
        "0 1*1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 1 0 6 0 6 0 2 0 2 25 50 75 | 16",
        // Stitches too short or too long to be an added lock, and no lock at all.
        "0 3 0 3 0 3 0 2 0 2 25 50 75 | 3",
        "0 8 0 8 0 2 0 2 25 50 75 | 3",
        "0 25 27 25 27 50 75 100 | 3",
    })
    void reportsWhatItDidWhereNoAddedLockIs(String line, int reported) {
        for (StitchPlan plan : bothWays(line)) {
            assertThat(ShortStitches.count(plan)).isEqualTo(reported);
        }
    }

    private static List<StitchPlan> bothWays(String line) {
        List<Command> commands = new ArrayList<>();
        for (String word : line.trim().split("\\s+")) {
            String[] repeat = word.split("\\*");
            int times = repeat.length == 1 ? 1 : Integer.parseInt(repeat[1]);
            for (int i = 0; i < times; i++) {
                commands.add(new Command.Stitch(new Point(Integer.parseInt(repeat[0]) / 10.0, 0)));
            }
        }
        return List.of(TestPlans.plan(commands.toArray(Command[]::new)),
                TestPlans.plan(commands.reversed().toArray(Command[]::new)));
    }
}
