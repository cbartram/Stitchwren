// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SmallDesign {
    static StitchPlan plan() {
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x204060, "Blue", "", ""), List.of(
                new Command.Jump(new Point(-10, -10)), new Command.Stitch(new Point(-10, -10)),
                new Command.Stitch(new Point(10, 10))))));
    }
}
