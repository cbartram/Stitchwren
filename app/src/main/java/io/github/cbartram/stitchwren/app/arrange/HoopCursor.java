// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.engine.arrange.Handle;

/** What the pointer looks like over the hoop. */
public enum HoopCursor {
    DEFAULT,
    MOVE,
    TURN,
    PAN_READY,
    PANNING,
    RESIZE_ACROSS,
    RESIZE_DOWN,
    /** Along the line from the top left to the bottom right. */
    RESIZE_FALLING,
    /** Along the line from the bottom left to the top right. */
    RESIZE_RISING;

    /** The cursor over a handle of a frame that is turned by an angle. */
    static HoopCursor of(Handle handle, double degrees) {
        if (handle == Handle.TURN) {
            return TURN;
        }
        double direction = Math.toDegrees(Math.atan2(FrameBox.down(handle), FrameBox.across(handle))) + degrees;
        return switch (Math.floorMod((int) Math.round(direction / 45), 4)) {
            case 0 -> RESIZE_ACROSS;
            case 1 -> RESIZE_FALLING;
            case 2 -> RESIZE_DOWN;
            default -> RESIZE_RISING;
        };
    }
}
