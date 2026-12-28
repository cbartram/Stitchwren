// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

/**
 * Tells a new press of Enter from one that is only held down, so that holding it presses nothing a second time.
 */
final class HeldEnter {
    private boolean down;

    /** @return whether this is a repeat of a press that was seen already */
    boolean pressed() {
        boolean repeat = down;
        down = true;
        return repeat;
    }

    /** The key was let go, or its release goes to another window. */
    void released() {
        down = false;
    }

    /**
     * Takes over a press that began elsewhere, such as in a dialog that Enter has just closed.
     *
     * @param held whether Enter was still down there
     */
    void carriedOver(boolean held) {
        down = held;
    }

    boolean isDown() {
        return down;
    }
}
