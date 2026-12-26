// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

/**
 * Which part of the hoop is on screen.
 *
 * @param centerX the position at the middle of the canvas, in millimeters
 * @param scale   logical pixels per millimeter
 */
record View(double centerX, double centerY, double scale) {
    private static final double MIN_SCALE = 1;
    private static final double MAX_SCALE = 400;

    static View fit(double width, double height, double fieldMm) {
        return new View(0, 0, Math.max(MIN_SCALE, Math.min(width, height) / (fieldMm * 1.08)));
    }

    View pan(double dx, double dy) {
        return new View(centerX - dx / scale, centerY - dy / scale, scale);
    }

    /** Zooms while the point under the cursor stays where it is. The cursor is relative to the canvas middle. */
    View zoom(double factor, double cursorX, double cursorY) {
        double next = Math.clamp(scale * factor, MIN_SCALE, MAX_SCALE);
        return new View(centerX + cursorX / scale - cursorX / next, centerY + cursorY / scale - cursorY / next, next);
    }
}
