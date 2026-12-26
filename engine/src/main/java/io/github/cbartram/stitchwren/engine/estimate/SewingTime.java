// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.estimate;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.time.Duration;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Estimates how long a plan takes to sew: the stitches at the highest speed of the machine, plus a set time for each
 * thread change. Real sewing is slower than the highest speed, so this is a rough value.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SewingTime {
    public static Duration estimate(StitchPlan plan, MachineProfile machine) {
        Duration sewing = Duration.ofMillis(Math.round(plan.stitchCount() * 60_000.0 / machine.stitchesPerMinute()));
        return sewing.plus(StartingValues.THREAD_CHANGE.multipliedBy(plan.threadChanges()));
    }
}
