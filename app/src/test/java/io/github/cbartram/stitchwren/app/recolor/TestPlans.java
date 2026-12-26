// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class TestPlans {
    static ThreadColor thread(int rgb, String code) {
        return new ThreadColor(rgb, "Thread " + code, "Test", code);
    }

    /** One small block for each thread, each at a place of its own. */
    static StitchPlan plan(ThreadColor... threads) {
        return plan(List.of(threads));
    }

    static StitchPlan plan(List<ThreadColor> threads) {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < threads.size(); i++) {
            Point from = new Point(i % 50, 0);
            blocks.add(new StitchBlock(threads.get(i), List.of(new Command.Jump(from), new Command.Stitch(from),
                    new Command.Stitch(new Point(i % 50, 2)))));
        }
        return new StitchPlan(blocks);
    }

    /** For each block, the first block that has the same thread. Equal plans of this mean equal grouping. */
    static List<Integer> groups(StitchPlan plan) {
        List<ThreadColor> threads = plan.blocks().stream().map(StitchBlock::thread).toList();
        return threads.stream().map(threads::indexOf).toList();
    }
}
