// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Plans {
    static final ThreadColor RED = PecPalette.threads().get(4);
    static final ThreadColor BLUE = PecPalette.threads().get(1);

    static Command stitch(double x, double y) {
        return new Command.Stitch(new Point(x, y));
    }

    static Command jump(double x, double y) {
        return new Command.Jump(new Point(x, y));
    }

    static Command trim() {
        return new Command.Trim();
    }

    static StitchBlock block(ThreadColor thread, Command... commands) {
        return new StitchBlock(thread, List.of(commands));
    }

    static StitchPlan plan(StitchBlock... blocks) {
        return new StitchPlan(List.of(blocks));
    }
}
