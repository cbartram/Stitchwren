// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

/**
 * Decides what one scroll event over the hoop does. A trackpad of a Mac goes on sending events after the fingers left
 * it. Those go on moving a design that was moving, and do nothing after a zoom, so that the zoom ends with the fingers
 * and a picture that still coasts doesn't turn into one.
 */
public final class WheelGesture {
    /** What an event does. */
    public enum Action {
        MOVE, ZOOM, NOTHING
    }

    /** Whether the last event that came from the fingers zoomed. */
    private boolean zoomed;

    /**
     * @param use      what the person chose for the wheel
     * @param shortcut whether Ctrl or Command is down
     * @param inertia  whether the event came after the fingers left
     * @param pinching whether the fingers are pinching, which zooms by itself
     */
    public Action action(WheelSettings.Use use, boolean shortcut, boolean inertia, boolean pinching) {
        if (inertia) {
            return zoomed || use == WheelSettings.Use.ZOOM || pinching ? Action.NOTHING : Action.MOVE;
        }
        zoomed = shortcut || use == WheelSettings.Use.ZOOM;
        if (shortcut) {
            return Action.ZOOM;
        }
        if (pinching) {
            return Action.NOTHING;
        }
        return zoomed ? Action.ZOOM : Action.MOVE;
    }
}
