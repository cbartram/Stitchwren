// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import java.util.Objects;

/**
 * One instruction to the machine. Positions are absolute.
 */
public sealed interface Command {
    /** Moves to a position and puts the needle down there. */
    record Stitch(Point to) implements Command {
        public Stitch {
            Objects.requireNonNull(to, "to");
        }
    }

    /** Moves to a position with the needle up. */
    record Jump(Point to) implements Command {
        public Jump {
            Objects.requireNonNull(to, "to");
        }
    }

    /** Cuts the thread at the current position. */
    record Trim() implements Command {
    }
}
