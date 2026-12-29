// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** The way of the needle to a part and from it, so that no thread is sewn across the design. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Travel {
    /** Whether the needle goes anywhere. */
    static boolean moves(List<Command> commands) {
        return commands.stream().anyMatch(command -> !(command instanceof Command.Trim));
    }

    /** The commands with a jump to the first stitch, unless a jump already comes before it. */
    static List<Command> arriving(List<Command> commands) {
        for (int at = 0; at < commands.size(); at++) {
            if (commands.get(at) instanceof Command.Jump) {
                break;
            }
            if (commands.get(at) instanceof Command.Stitch(Point to)) {
                List<Command> led = new ArrayList<>(commands);
                led.add(at, new Command.Jump(to));
                return led;
            }
        }
        return commands;
    }

    /** The commands with a trim after the last stitch, unless the thread is already cut there. */
    static List<Command> cut(List<Command> commands) {
        for (int at = commands.size() - 1; at >= 0; at--) {
            if (commands.get(at) instanceof Command.Trim) {
                break;
            }
            if (commands.get(at) instanceof Command.Stitch) {
                List<Command> cut = new ArrayList<>(commands);
                cut.add(at + 1, new Command.Trim());
                return cut;
            }
        }
        return commands;
    }
}
