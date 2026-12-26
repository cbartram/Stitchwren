// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Platform;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

/**
 * Approach B: draws tiles with Java2D on background threads, and shows them through a {@link PixelBuffer}. A zoom
 * gesture stretches the tiles that exist, and sharp ones replace them when it stops.
 */
final class TilePainter implements Painter {
    private static final int TILE = 512;
    /** How many tiles around the visible ones to draw ahead of time and to keep. */
    private static final int AHEAD = 1;
    private static final int KEEP = 2;

    private record Key(int x, int y) {
    }

    /** All tiles of one zoom level. The scale is in device pixels per millimeter. */
    private static final class Level {
        private final double scale;
        private final Map<Key, Image> tiles = new HashMap<>();
        private final Map<Key, Boolean> requested = new HashMap<>();
        private volatile boolean stale;

        private Level(double scale) {
            this.scale = scale;
        }
    }

    private final ExecutorService workers = Executors.newFixedThreadPool(
            Math.max(1, Runtime.getRuntime().availableProcessors() - 2), task -> {
                Thread thread = new Thread(task, "tile painter");
                thread.setDaemon(true);
                return thread;
            });
    private final Runnable onTileReady;
    private Segments segments;
    private Level level;
    private Level previous;
    private boolean dark;
    private boolean sharp;

    TilePainter(Runnable onTileReady) {
        this.onTileReady = onTileReady;
    }

    @Override
    public void show(Segments next) {
        segments = next;
        forget();
    }

    @Override
    public boolean sharp() {
        return sharp;
    }

    private void forget() {
        if (level != null) {
            level.stale = true;
        }
        level = null;
        previous = null;
    }

    @Override
    public void paint(Surface surface, View view, boolean zooming) {
        if (surface.dark() != dark) {
            dark = surface.dark();
            forget();
        }
        double wanted = view.scale() * surface.pixelRatio();
        if (level == null || !zooming && level.scale != wanted) {
            if (level != null) {
                level.stale = true;
                previous = level.tiles.isEmpty() ? previous : level;
            }
            level = new Level(wanted);
        }
        GraphicsContext gc = surface.gc();
        Color background = new Color(surface.background());
        gc.setFill(javafx.scene.paint.Color.rgb(background.getRed(), background.getGreen(), background.getBlue()));
        gc.fillRect(0, 0, surface.width(), surface.height());
        boolean complete = request(surface, view);
        if (!complete && previous != null) {
            draw(surface, view, previous);
        }
        draw(surface, view, level);
        if (complete) {
            previous = null;
        }
        sharp = complete && level.scale == wanted;
    }

    /** Asks for missing tiles, nearest to the middle first, and returns whether all visible ones are there. */
    private boolean request(Surface surface, View view) {
        double stretch = view.scale() * surface.pixelRatio() / level.scale;
        double halfWidth = surface.width() * surface.pixelRatio() / 2 / stretch;
        double halfHeight = surface.height() * surface.pixelRatio() / 2 / stretch;
        double middleX = view.centerX() * level.scale;
        double middleY = view.centerY() * level.scale;
        int left = (int) Math.floor((middleX - halfWidth) / TILE);
        int right = (int) Math.floor((middleX + halfWidth) / TILE);
        int top = (int) Math.floor((middleY - halfHeight) / TILE);
        int bottom = (int) Math.floor((middleY + halfHeight) / TILE);
        level.tiles.keySet().removeIf(key -> key.x < left - KEEP || key.x > right + KEEP
                || key.y < top - KEEP || key.y > bottom + KEEP);
        level.requested.keySet().removeIf(key -> key.x < left - KEEP || key.x > right + KEEP
                || key.y < top - KEEP || key.y > bottom + KEEP);

        boolean complete = true;
        List<Key> missing = new ArrayList<>();
        // While zooming out, a stretched level could need any number of tiles, so nothing new is drawn then.
        boolean stretched = stretch != 1;
        for (int y = top - AHEAD; y <= bottom + AHEAD; y++) {
            for (int x = left - AHEAD; x <= right + AHEAD; x++) {
                Key key = new Key(x, y);
                boolean visible = x >= left && x <= right && y >= top && y <= bottom;
                complete &= !visible || level.tiles.containsKey(key);
                if (!stretched && !level.requested.containsKey(key)) {
                    missing.add(key);
                }
            }
        }
        missing.sort(Comparator.comparingDouble(key -> Math.hypot((key.x + 0.5) * TILE - middleX,
                (key.y + 0.5) * TILE - middleY)));
        for (Key key : missing) {
            level.requested.put(key, true);
            Level target = level;
            Segments source = segments;
            int background = surface.background();
            int fieldLine = surface.fieldLine();
            workers.execute(() -> {
                if (target.stale) {
                    return;
                }
                BufferedImage picture = drawTile(source, target.scale, key, background, fieldLine);
                Platform.runLater(() -> {
                    if (target.requested.containsKey(key)) {
                        target.tiles.put(key, toImage(picture));
                        onTileReady.run();
                    }
                });
            });
        }
        return complete;
    }

    private static void draw(Surface surface, View view, Level source) {
        double ratio = surface.pixelRatio();
        double stretch = view.scale() * ratio / source.scale;
        // Whole device pixels keep the tiles sharp and leave no seams between them.
        double originX = Math.rint(surface.width() * ratio / 2 - view.centerX() * view.scale() * ratio);
        double originY = Math.rint(surface.height() * ratio / 2 - view.centerY() * view.scale() * ratio);
        source.tiles.forEach((key, image) -> {
            double left = Math.rint(originX + key.x * TILE * stretch);
            double top = Math.rint(originY + key.y * TILE * stretch);
            double right = Math.rint(originX + (key.x + 1) * TILE * stretch);
            double bottom = Math.rint(originY + (key.y + 1) * TILE * stretch);
            if (right > 0 && bottom > 0 && left < surface.width() * ratio && top < surface.height() * ratio) {
                surface.gc().drawImage(image, left / ratio, top / ratio, (right - left) / ratio,
                        (bottom - top) / ratio);
            }
        });
    }

    private static Image toImage(BufferedImage picture) {
        int[] pixels = ((DataBufferInt) picture.getRaster().getDataBuffer()).getData();
        return new WritableImage(new PixelBuffer<>(TILE, TILE, IntBuffer.wrap(pixels),
                PixelFormat.getIntArgbPreInstance()));
    }

    private static BufferedImage drawTile(Segments segments, double scale, Key key, int background, int fieldLine) {
        BufferedImage picture = new BufferedImage(TILE, TILE, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = picture.createGraphics();
        g.setColor(new Color(background));
        g.fillRect(0, 0, TILE, TILE);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(-key.x * (double) TILE, -key.y * (double) TILE);
        g.scale(scale, scale);
        g.setColor(new Color(fieldLine));
        g.setStroke(new BasicStroke((float) (1 / scale)));
        g.draw(new Rectangle2D.Double(-FIELD_MM / 2, -FIELD_MM / 2, FIELD_MM, FIELD_MM));

        g.setStroke(new BasicStroke((float) THREAD_WIDTH_MM, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double minX = key.x * TILE / scale - THREAD_WIDTH_MM;
        double minY = key.y * TILE / scale - THREAD_WIDTH_MM;
        double maxX = (key.x + 1) * TILE / scale + THREAD_WIDTH_MM;
        double maxY = (key.y + 1) * TILE / scale + THREAD_WIDTH_MM;
        float[] at = segments.coordinates;
        for (int chunk = 0; chunk < segments.chunks(); chunk++) {
            if (!segments.chunkTouches(chunk, minX, minY, maxX, maxY)) {
                continue;
            }
            int start = chunk * Segments.CHUNK;
            int end = segments.chunkEnd(chunk);
            Path2D.Float path = new Path2D.Float(Path2D.WIND_NON_ZERO, 2 * Segments.CHUNK);
            for (int i = start; i < end; i++) {
                if (i > start && segments.rgb[i] != segments.rgb[i - 1]) {
                    g.setColor(new Color(segments.rgb[i - 1]));
                    g.draw(path);
                    path.reset();
                }
                var last = path.getCurrentPoint();
                if (last == null || last.getX() != at[4 * i] || last.getY() != at[4 * i + 1]) {
                    path.moveTo(at[4 * i], at[4 * i + 1]);
                }
                path.lineTo(at[4 * i + 2], at[4 * i + 3]);
            }
            g.setColor(new Color(segments.rgb[end - 1]));
            g.draw(path);
        }
        g.dispose();
        return picture;
    }
}
