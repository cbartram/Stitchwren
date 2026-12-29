// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import java.util.function.IntSupplier;

/**
 * Where a drag of the handle of the timeline is. It goes where the pointer is. With Shift it moves finely from where it
 * stood, one stitch for each pixel, which reaches every stitch of a design of any size. A drag that was fine stays fine
 * until the mouse is released, so that letting go of Shift moves nothing.
 */
public final class HandleDrag {
    private boolean fine;
    private double from;
    private int stood;

    /**
     * @param x        where the pointer is
     * @param position how far the design is sewn now
     * @param all      the stitches of the design
     * @param there    the position that belongs to the place of the pointer
     * @return the position to go to
     */
    public int to(double x, boolean shift, int position, int all, IntSupplier there) {
        if (!fine) {
            if (!shift) {
                return there.getAsInt();
            }
            fine = true;
            from = x;
            stood = position;
        }
        int wanted = stood + (int) Math.round(x - from);
        int reached = Math.clamp(wanted, 0, all);
        if (reached != wanted) {
            // Past an end the drag starts again from there, so that turning around moves at once.
            from = x;
            stood = reached;
        }
        return reached;
    }

    public void release() {
        fine = false;
    }
}
