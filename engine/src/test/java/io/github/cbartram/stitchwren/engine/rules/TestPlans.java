// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class TestPlans {
    static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);
    static final ThreadColor BLACK = new ThreadColor(0, "Black", "", "");

    static StitchPlan plan(Command... commands) {
        return new StitchPlan(List.of(new StitchBlock(BLACK, List.of(commands))));
    }

    static List<String> codes(Command... commands) {
        return PlanValidator.validate(plan(commands), MACHINE).stream().map(Finding::code).toList();
    }

    static Command stitch(double x, double y) {
        return new Command.Stitch(new Point(x, y));
    }

    static Command jump(double x, double y) {
        return new Command.Jump(new Point(x, y));
    }
}
