// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

/** What designs are lined up at. */
public enum Alignment {
    LEFT(Axis.X, -1),
    CENTER(Axis.X, 0),
    RIGHT(Axis.X, 1),
    TOP(Axis.Y, -1),
    MIDDLE(Axis.Y, 0),
    BOTTOM(Axis.Y, 1);

    final Axis axis;
    /** -1 for the low edge, 0 for the middle, 1 for the high edge. */
    final int side;

    Alignment(Axis axis, int side) {
        this.axis = axis;
        this.side = side;
    }
}
