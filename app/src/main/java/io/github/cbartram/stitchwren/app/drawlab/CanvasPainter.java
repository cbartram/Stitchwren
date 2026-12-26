// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

import io.github.cbartram.stitchwren.core.StitchPlan;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;

/**
 * Approach A: draws every visible stitch straight onto the canvas in every frame. Paths instead of single lines were
 * tried too, and took seconds for one frame.
 */
final class CanvasPainter implements Painter {
    private Segments segments;

    @Override
    public void show(StitchPlan plan) {
        segments = Segments.of(plan);
    }

    @Override
    public boolean sharp() {
        return true;
    }

    @Override
    public void paint(Surface surface, View view, boolean zooming) {
        GraphicsContext gc = surface.gc();
        gc.setFill(color(surface.background()));
        gc.fillRect(0, 0, surface.width(), surface.height());
        double scale = view.scale();
        double left = surface.width() / 2 - view.centerX() * scale;
        double top = surface.height() / 2 - view.centerY() * scale;
        gc.setStroke(color(surface.fieldLine()));
        gc.setLineWidth(1);
        gc.strokeRect(left - FIELD_MM / 2 * scale, top - FIELD_MM / 2 * scale, FIELD_MM * scale, FIELD_MM * scale);

        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineWidth(THREAD_WIDTH_MM * scale);
        double minX = (-left) / scale - THREAD_WIDTH_MM;
        double minY = (-top) / scale - THREAD_WIDTH_MM;
        double maxX = (surface.width() - left) / scale + THREAD_WIDTH_MM;
        double maxY = (surface.height() - top) / scale + THREAD_WIDTH_MM;
        float[] at = segments.coordinates;
        int current = -1;
        for (int chunk = 0; chunk < segments.chunks(); chunk++) {
            if (!segments.chunkTouches(chunk, minX, minY, maxX, maxY)) {
                continue;
            }
            for (int i = chunk * Segments.CHUNK; i < segments.chunkEnd(chunk); i++) {
                if (segments.rgb[i] != current) {
                    current = segments.rgb[i];
                    gc.setStroke(color(current));
                }
                gc.strokeLine(left + at[4 * i] * scale, top + at[4 * i + 1] * scale,
                        left + at[4 * i + 2] * scale, top + at[4 * i + 3] * scale);
            }
        }
    }

    private static Color color(int rgb) {
        return Color.rgb(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF);
    }
}
