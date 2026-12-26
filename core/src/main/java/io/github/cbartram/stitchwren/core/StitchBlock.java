// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import java.util.List;
import java.util.Objects;

/**
 * Everything sewn with one thread before the machine stops for the next one.
 */
public record StitchBlock(ThreadColor thread, List<Command> commands) {
    public StitchBlock {
        Objects.requireNonNull(thread, "thread");
        commands = List.copyOf(commands);
    }

    public int stitchCount() {
        int count = 0;
        for (Command command : commands) {
            if (command instanceof Command.Stitch) {
                count++;
            }
        }
        return count;
    }
}
