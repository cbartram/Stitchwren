// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

import io.github.cbartram.stitchwren.core.StitchPlan;
import javafx.scene.canvas.GraphicsContext;

/**
 * One way to draw the design. All calls come from the JavaFX thread.
 */
interface Painter {
    double THREAD_WIDTH_MM = 0.4;
    double FIELD_MM = 100;

    /** What to draw on, and how. */
    record Surface(GraphicsContext gc, double width, double height, double pixelRatio, boolean dark) {
        int background() {
            return dark ? 0x2B2B2D : 0xF7F5F0;
        }

        int fieldLine() {
            return dark ? 0x7A7A80 : 0x9A9A9A;
        }
    }

    /**
     * @param zooming whether a zoom gesture is running
     */
    void paint(Surface surface, View view, boolean zooming);

    /** Whether the last picture was complete and sharp. */
    boolean sharp();

    void show(StitchPlan plan);
}
