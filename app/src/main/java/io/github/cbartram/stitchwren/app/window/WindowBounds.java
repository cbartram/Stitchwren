// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.window;

import java.util.List;

/**
 * The place and size of a window, or of a screen, in screen coordinates.
 */
public record WindowBounds(double x, double y, double width, double height) {
    /** Widens and heightens these bounds to at least the given size. */
    public WindowBounds atLeast(double minWidth, double minHeight) {
        return new WindowBounds(x, y, Math.max(width, minWidth), Math.max(height, minHeight));
    }

    /**
     * Moves and shrinks these bounds until they lie on one screen, which is the screen that shows most of them. Bounds
     * that no screen shows, for example after a monitor is gone, go to the middle of the first screen.
     *
     * @param screens the usable part of each screen, the main screen first
     */
    public WindowBounds onto(List<WindowBounds> screens) {
        WindowBounds screen = screens.getFirst();
        double shown = 0;
        for (WindowBounds each : screens) {
            double overlap = overlap(each);
            if (overlap > shown) {
                screen = each;
                shown = overlap;
            }
        }
        double newWidth = Math.min(width, screen.width);
        double newHeight = Math.min(height, screen.height);
        if (shown == 0) {
            return new WindowBounds(screen.x + (screen.width - newWidth) / 2,
                    screen.y + (screen.height - newHeight) / 2, newWidth, newHeight);
        }
        return new WindowBounds(Math.clamp(x, screen.x, screen.x + screen.width - newWidth),
                Math.clamp(y, screen.y, screen.y + screen.height - newHeight), newWidth, newHeight);
    }

    private double overlap(WindowBounds other) {
        double across = Math.min(x + width, other.x + other.width) - Math.max(x, other.x);
        double down = Math.min(y + height, other.y + other.height) - Math.max(y, other.y);
        return across > 0 && down > 0 ? across * down : 0;
    }
}
