// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

/**
 * The handles of a selected design. They sit on the box around its stitches as read, which turns with the design. Left
 * and top are those of the box at angle 0 on screen, also for a mirrored design.
 */
public enum Handle {
    TOP_LEFT(-1, -1),
    TOP(0, -1),
    TOP_RIGHT(1, -1),
    RIGHT(1, 0),
    BOTTOM_RIGHT(1, 1),
    BOTTOM(0, 1),
    BOTTOM_LEFT(-1, 1),
    LEFT(-1, 0),
    /** Above the middle of the top side. Dragging it turns the design. */
    TURN(0, -1);

    final int across;
    final int down;

    Handle(int across, int down) {
        this.across = across;
        this.down = down;
    }
}
