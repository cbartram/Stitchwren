// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.watch.SewOrder;
import io.github.cbartram.stitchwren.app.watch.SewnScheduler;
import io.github.cbartram.stitchwren.core.Point;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import javafx.scene.shape.StrokeLineCap;

/**
 * What the hoop shows while a design is watched: the picture part way through sewing, and on it a ring where the needle
 * is, and for the last of them in the part that is being sewn a small cross where the thread was cut and a dashed line
 * where the needle moved without sewing. {@link SewnScheduler} draws the picture, on threads that only live while
 * something is watched.
 */
final class SewnLayer extends Group {
    /** Half the width of the cross of a trim, smaller where the design is small on screen. */
    private static final double LARGEST_TRIM = 3.5;
    private static final double SMALLEST_TRIM = 1.5;
    private static final double NEEDLE = 8;
    /** Only the last trims and jumps before the needle are marked: more would cover the design and take too long. */
    static final int MARKED = 20;
    /** While the scale changes, how long one picture is stretched before another one is asked for. */
    private static final long WHILE_ZOOMING_NANOS = 150_000_000;

    /** One block of the picture. Its image is written again when the block changes. */
    private static final class Tile {
        private final ImageView view = new ImageView();
        private final IntBuffer pixels;
        private final PixelBuffer<IntBuffer> buffer;
        private int[] shown;

        private Tile(int size) {
            pixels = IntBuffer.allocate(size * size);
            buffer = new PixelBuffer<>(size, size, pixels, PixelFormat.getIntArgbPreInstance());
            view.setImage(new WritableImage(buffer));
        }

        private void show(int[] next) {
            if (next != shown) {
                shown = next;
                pixels.put(0, next);
                buffer.updateBuffer(_ -> null);
            }
        }
    }

    private record Place(int x, int y) {
    }

    private final Runnable onFrame;
    private final Runnable onFailure;
    /** What the painting thread runs before each picture. A test makes it fail. */
    Runnable beforeDraw = () -> { };
    private final Group picture = new Group();
    private final Map<Place, Tile> tiles = new HashMap<>();
    private final Path trimsBehind = path(Color.WHITE, 3.5);
    private final Path trims = path(Color.web("#202020"), 1.4);
    private final Path jumpsBehind = path(Color.color(1, 1, 1, 0.7), 2.5);
    private final Path jumps = path(Color.web("#303030"), 1);
    private final Group needle = needle();
    private SewnScheduler scheduler;
    private SewnScheduler.Request asked;
    private SewnScheduler.Frame frame;
    private long askedAt;
    private int frames;

    SewnLayer(Runnable onFrame, Runnable onFailure) {
        this.onFrame = onFrame;
        this.onFailure = onFailure;
        setMouseTransparent(true);
        jumps.getStrokeDashArray().addAll(4.0, 3.0);
        jumps.setStrokeLineCap(StrokeLineCap.BUTT);
        getChildren().addAll(picture, jumpsBehind, jumps, trimsBehind, trims, needle);
        setVisible(false);
    }

    /** Whether the picture of a watched design is there to see. */
    boolean showsPicture() {
        return frame != null;
    }

    /** How many pieces of lines the marks of trims and jumps are drawn with, each of them twice. */
    int marks() {
        return trims.getElements().size() + trimsBehind.getElements().size() + jumps.getElements().size()
                + jumpsBehind.getElements().size();
    }

    /** How many stitches the picture on screen holds. Only while {@link #showsPicture}. */
    int stitches() {
        return frame.stitches();
    }

    /** How many pictures have arrived, for the measurement of the frame rate. */
    int frames() {
        return frames;
    }

    /** Lets go of the threads, the pictures and the design. */
    void close() {
        if (scheduler != null) {
            scheduler.close();
            scheduler = null;
        }
        asked = null;
        frame = null;
        tiles.clear();
        picture.getChildren().clear();
        clearMarks();
        setVisible(false);
    }

    /**
     * Brings the layer up to date.
     *
     * @param look    how the picture should look, at the scale of the view in device pixels
     * @param zooming whether the scale is still changing. The picture that exists is then stretched
     */
    void show(SewnScheduler.Look look, SewOrder order, int position, HoopView view, double ratio, double width,
              double height, boolean zooming) {
        setVisible(true);
        if (scheduler == null) {
            scheduler = new SewnScheduler(Platform::runLater, this::accept, onFailure, beforeDraw);
        }
        int pixelWidth = (int) Math.ceil(width * ratio);
        int pixelHeight = (int) Math.ceil(height * ratio);
        long now = System.nanoTime();
        if (pixelWidth > 0 && pixelHeight > 0 && (!zooming || now - askedAt > WHILE_ZOOMING_NANOS)) {
            SewnScheduler.Request next = new SewnScheduler.Request(look, view.centerX(), view.centerY(), pixelWidth,
                    pixelHeight, position);
            if (!next.equals(asked)) {
                asked = next;
                askedAt = now;
                scheduler.request(next);
            }
        }
        double scale = view.scale() * ratio;
        // Whole device pixels, on the same grid as the tiles of the whole design.
        double originX = Math.rint(width * ratio / 2 - view.centerX() * scale);
        double originY = Math.rint(height * ratio / 2 - view.centerY() * scale);
        place(originX, originY, scale, ratio);
        // The marks belong to the picture that is there, which can be a little behind the position.
        if (frame == null) {
            clearMarks();
        } else {
            mark(order, frame.stitches(), originX, originY, scale, ratio, width, height);
        }
    }

    private void clearMarks() {
        for (Path path : new Path[] {trims, trimsBehind, jumps, jumpsBehind}) {
            path.getElements().clear();
        }
        needle.setVisible(false);
    }

    private void accept(SewnScheduler.Frame next) {
        if (scheduler == null || next.look().plan() != asked.look().plan()) {
            return;
        }
        if (frame == null || next.look().blockSize() != frame.look().blockSize()) {
            tiles.clear();
        }
        frame = next;
        frames++;
        int size = next.look().blockSize();
        Map<Place, Tile> kept = new HashMap<>();
        for (SewnScheduler.Block block : next.blocks()) {
            Place place = new Place(block.x(), block.y());
            Tile tile = tiles.get(place);
            if (tile == null) {
                tile = new Tile(size);
            }
            tile.show(block.pixels());
            kept.put(place, tile);
        }
        tiles.clear();
        tiles.putAll(kept);
        picture.getChildren().setAll(tiles.values().stream().map(tile -> tile.view).toList());
        onFrame.run();
    }

    private void place(double originX, double originY, double scale, double ratio) {
        if (frame == null) {
            return;
        }
        double size = frame.look().blockSize() * (scale / frame.look().scale());
        tiles.forEach((place, tile) -> {
            double left = Math.rint(originX + place.x() * size);
            double top = Math.rint(originY + place.y() * size);
            tile.view.setX(left / ratio);
            tile.view.setY(top / ratio);
            tile.view.setFitWidth((Math.rint(originX + (place.x() + 1) * size) - left) / ratio);
            tile.view.setFitHeight((Math.rint(originY + (place.y() + 1) * size) - top) / ratio);
        });
    }

    private void mark(SewOrder order, int position, double originX, double originY, double scale, double ratio,
                      double width, double height) {
        trims.getElements().clear();
        double arm = Math.clamp(scale / ratio, SMALLEST_TRIM, LARGEST_TRIM);
        trims.setStrokeWidth(arm / 2.5);
        trimsBehind.setStrokeWidth(arm);
        for (SewOrder.Trim trim : order.trimsOfPartAt(position, MARKED)) {
            double x = (originX + trim.at().x() * scale) / ratio;
            double y = (originY + trim.at().y() * scale) / ratio;
            if (x > -arm && y > -arm && x < width + arm && y < height + arm) {
                trims.getElements().addAll(new MoveTo(x - arm, y - arm), new LineTo(x + arm, y + arm),
                        new MoveTo(x - arm, y + arm), new LineTo(x + arm, y - arm));
            }
        }
        trimsBehind.getElements().setAll(trims.getElements().stream().map(SewnLayer::copy).toList());
        jumps.getElements().clear();
        for (SewOrder.Jump jump : order.jumpsOfPartAt(position, MARKED)) {
            Point from = jump.from();
            Point to = jump.to();
            jumps.getElements().addAll(
                    new MoveTo((originX + from.x() * scale) / ratio, (originY + from.y() * scale) / ratio),
                    new LineTo((originX + to.x() * scale) / ratio, (originY + to.y() * scale) / ratio));
        }
        jumpsBehind.getElements().setAll(jumps.getElements().stream().map(SewnLayer::copy).toList());
        Point at = order.needle(position).orElse(null);
        needle.setVisible(at != null);
        if (at != null) {
            needle.setTranslateX((originX + at.x() * scale) / ratio);
            needle.setTranslateY((originY + at.y() * scale) / ratio);
        }
    }

    private static PathElement copy(PathElement element) {
        return element instanceof MoveTo move ? new MoveTo(move.getX(), move.getY())
                : new LineTo(((LineTo) element).getX(), ((LineTo) element).getY());
    }

    private static Path path(Color color, double width) {
        Path path = new Path();
        path.setStroke(color);
        path.setStrokeWidth(width);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        return path;
    }

    /** Dark on a light edge, so that it is seen on a thread of any color. */
    private static Group needle() {
        Group group = new Group();
        for (boolean edge : new boolean[] {true, false}) {
            Color color = edge ? Color.WHITE : Color.web("#111111");
            double wide = edge ? 4 : 1.6;
            Circle ring = new Circle(NEEDLE, Color.TRANSPARENT);
            ring.setStroke(color);
            ring.setStrokeWidth(wide);
            group.getChildren().add(ring);
            for (int[] way : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                Line tick = new Line(way[0] * NEEDLE, way[1] * NEEDLE, way[0] * 1.8 * NEEDLE, way[1] * 1.8 * NEEDLE);
                tick.setStroke(color);
                tick.setStrokeWidth(wide);
                tick.setStrokeLineCap(StrokeLineCap.ROUND);
                group.getChildren().add(tick);
            }
        }
        return group;
    }
}
