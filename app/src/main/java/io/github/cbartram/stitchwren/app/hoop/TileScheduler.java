// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Cuts the picture of the hoop into tiles, draws them on threads of its own and keeps the ones near the view.
 *
 * <p>Tiles of one scale and content make a layer. The front layer is the one being filled. The back layer is an older
 * one that stays on screen until the front one can take its place. While only the scale differs, it shows below the
 * front one, stretched, and it only gives way to a layer that covers at least as much of the view. While the content
 * differs, it shows alone, and it is dropped as soon as it no longer covers the whole view. So a change never shows
 * half done, and two contents never show side by side.
 *
 * <p>All methods are for the user interface thread, apart from {@link #drawNext}.
 *
 * @param <I> a tile as the user interface shows it
 */
public final class TileScheduler<I> implements AutoCloseable {
    /** The width and height of a tile, in device pixels. */
    public static final int TILE = 512;
    /** How many tiles around the visible ones are drawn ahead of time. */
    static final int AHEAD = 1;
    /** How many tiles around the visible ones are kept. */
    static final int KEEP = 2;
    /** How many tiles are kept at most, 1 MB each. Only the visible ones may be more than this. */
    public static final int MAX_TILES = 240;

    /** Where a tile goes, in whole device pixels from the upper left corner of the canvas. */
    public record Placed<I>(I image, double left, double top, double right, double bottom) {
    }

    /**
     * What to paint.
     *
     * @param tiles    in the order to draw them
     * @param fabric   the color to paint where there is no tile yet
     * @param complete whether no visible tile of the wanted content is still to come, even if stretched
     * @param sharp    whether they are also drawn at the wanted scale
     * @param failed   whether a visible tile of the wanted content couldn't be drawn
     * @param outdated whether an older content left the screen before the wanted one was complete
     */
    public record Picture<I>(List<Placed<I>> tiles, int fabric, boolean complete, boolean sharp, boolean failed,
                             boolean outdated) {
    }

    private record Key(int x, int y) {
    }

    private static final class Layer<I> {
        private final HoopContent content;
        private final double scale;
        private final Map<Key, I> tiles = new HashMap<>();
        private final Set<Key> failed = new HashSet<>();
        private boolean complete;

        private Layer(HoopContent content, double scale) {
            this.content = content;
            this.scale = scale;
        }
    }

    private record Job<I>(Layer<I> layer, Key key) {
    }

    /** The visible part, in tiles of one layer and in its pixels. */
    private record Range(int left, int top, int right, int bottom, double middleX, double middleY) {
        private boolean contains(Key key, int around) {
            return key.x >= left - around && key.x <= right + around
                    && key.y >= top - around && key.y <= bottom + around;
        }

        private long count() {
            return (right - left + 1L) * (bottom - top + 1L);
        }

        private double distance(Key key) {
            return Math.hypot((key.x + 0.5) * TILE - middleX, (key.y + 0.5) * TILE - middleY);
        }
    }

    private final BiFunction<HoopContent, PixelArea, BufferedImage> renderer;
    private final Function<BufferedImage, I> toImage;
    private final Executor userInterface;
    private final Runnable onTile;
    private final int maxTiles;
    private final List<Thread> threads = new ArrayList<>();
    /** Guarded by this, as are running and closed. */
    private final Queue<Job<I>> waiting = new ArrayDeque<>();
    private final Set<Job<I>> running = new HashSet<>();
    private boolean closed;
    private Layer<I> front;
    private Layer<I> back;

    /**
     * @param toImage       makes a drawn tile ready to show, on the user interface thread
     * @param userInterface runs work on the user interface thread
     * @param onTile        called on that thread when a new tile is there
     * @param threadCount   how many threads draw. With none, the caller draws with {@link #drawNext}
     */
    public TileScheduler(Function<BufferedImage, I> toImage, Executor userInterface, Runnable onTile,
                         int threadCount, int maxTiles) {
        this((content, area) -> PlanRenderer.render(content.prepared(), area, content.options()), toImage,
                userInterface, onTile, threadCount, maxTiles);
    }

    TileScheduler(BiFunction<HoopContent, PixelArea, BufferedImage> renderer, Function<BufferedImage, I> toImage,
                  Executor userInterface, Runnable onTile, int threadCount, int maxTiles) {
        this.renderer = renderer;
        this.toImage = toImage;
        this.userInterface = userInterface;
        this.onTile = onTile;
        this.maxTiles = maxTiles;
        for (int i = 0; i < threadCount; i++) {
            Thread thread = new Thread(this::work, "tile painter " + i);
            thread.setDaemon(true);
            // The threads of the user interface come first, so that drawing tiles costs no frames.
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            threads.add(thread);
            thread.start();
        }
    }

    /** Forgets all tiles and waiting work, for when another design is opened. */
    public void clear() {
        front = null;
        back = null;
        synchronized (this) {
            waiting.clear();
        }
    }

    /**
     * Asks for the tiles that are missing in a view, nearest to the middle first, drops the ones far from it and says
     * what to paint now.
     *
     * @param centerX the position at the middle of the canvas, in millimeters
     * @param scale   device pixels per millimeter
     * @param width   of the canvas, in device pixels
     * @param zooming whether the scale is still changing. The tiles that exist are then stretched
     */
    public Picture<I> update(HoopContent content, double centerX, double centerY, double scale, int width,
                             int height, boolean zooming) {
        Objects.requireNonNull(content, "content");
        if (front == null || front.content != content || !zooming && front.scale != scale) {
            replaceFront(new Layer<>(content, scale), centerX, centerY, scale, width, height);
        }
        double stretch = scale / front.scale;
        Range range = range(front.scale, centerX, centerY, stretch, width, height);
        // Counted from the tiles that exist, because a view that is zoomed far out spans millions of them.
        long arrived = front.tiles.keySet().stream().filter(key -> range.contains(key, 0)).count();
        long lost = front.failed.stream().filter(key -> range.contains(key, 0)).count();
        // A tile that can't be drawn doesn't come, so nothing waits for it.
        boolean complete = arrived + lost == range.count();
        boolean failed = lost > 0;
        front.complete = complete;
        boolean sharp = complete && front.scale == scale;
        if (sharp) {
            back = null;
        }
        front.tiles.keySet().removeIf(key -> !range.contains(key, KEEP));
        Range behind = null;
        if (back != null) {
            behind = range(back.scale, centerX, centerY, scale / back.scale, width, height);
            Range kept = behind;
            back.tiles.keySet().removeIf(key -> !kept.contains(key, KEEP));
        }
        limit(range, behind);
        // While zooming, a stretched layer could need any number of tiles, so nothing new is drawn then.
        request(stretch == 1 ? range : null);

        boolean outdated = false;
        if (back != null && back.content != front.content) {
            List<Placed<I>> old = new ArrayList<>();
            place(old, back, centerX, centerY, scale, width, height);
            if (!complete && area(old, width, height) == (double) width * height) {
                return new Picture<>(old, back.content.fabric(), false, false, failed, false);
            }
            // The new content is complete, or the old one would show next to it.
            outdated = !complete;
            back = null;
        }
        List<Placed<I>> placed = new ArrayList<>();
        if (back != null && !complete) {
            place(placed, back, centerX, centerY, scale, width, height);
        }
        place(placed, front, centerX, centerY, scale, width, height);
        return new Picture<>(placed, content.fabric(), complete, sharp, failed, outdated);
    }

    /** The front layer moves to the back, unless the one there is of more use. */
    private void replaceFront(Layer<I> next, double centerX, double centerY, double scale, int width, int height) {
        if (front != null && !front.tiles.isEmpty()) {
            boolean better;
            if (back == null) {
                better = true;
            } else if (back.content != front.content) {
                better = front.complete;
            } else {
                better = covered(front, centerX, centerY, scale, width, height)
                        >= covered(back, centerX, centerY, scale, width, height);
            }
            if (better) {
                back = front;
            }
        }
        front = next;
    }

    /** How many pixels of the canvas the tiles of a layer cover. */
    private double covered(Layer<I> layer, double centerX, double centerY, double scale, int width, int height) {
        List<Placed<I>> placed = new ArrayList<>();
        place(placed, layer, centerX, centerY, scale, width, height);
        return area(placed, width, height);
    }

    /** The pixels of the canvas under some tiles of one layer, which don't overlap. */
    private static <I> double area(List<Placed<I>> placed, int width, int height) {
        return placed.stream().mapToDouble(tile -> (Math.min(tile.right(), width) - Math.max(tile.left(), 0))
                * (Math.min(tile.bottom(), height) - Math.max(tile.top(), 0))).sum();
    }

    private static Range range(double layerScale, double centerX, double centerY, double stretch, int width,
                               int height) {
        double middleX = centerX * layerScale;
        double middleY = centerY * layerScale;
        double halfWidth = width / 2.0 / stretch;
        double halfHeight = height / 2.0 / stretch;
        // One pixel less on the far side, so that a canvas that ends on a tile edge doesn't ask for the next tile.
        return new Range(tileAt(middleX - halfWidth), tileAt(middleY - halfHeight),
                tileAt(middleX + halfWidth - 1), tileAt(middleY + halfHeight - 1), middleX, middleY);
    }

    private static int tileAt(double pixel) {
        return (int) Math.floor(pixel / TILE);
    }

    /** Drops tiles until no more than the limit are left: the back layer first, then the farthest hidden ones. */
    private void limit(Range range, Range behind) {
        int excess = tileCount() - maxTiles;
        if (excess > 0 && back != null) {
            excess -= drop(back, behind, excess, true);
        }
        if (excess > 0) {
            drop(front, range, excess, false);
        }
    }

    private static <I> int drop(Layer<I> layer, Range range, int excess, boolean alsoVisible) {
        List<Key> candidates = layer.tiles.keySet().stream()
                .filter(key -> alsoVisible || !range.contains(key, 0))
                .sorted(Comparator.<Key>comparingDouble(range::distance).reversed())
                .limit(excess)
                .toList();
        candidates.forEach(layer.tiles::remove);
        return candidates.size();
    }

    private void request(Range range) {
        List<Job<I>> jobs = new ArrayList<>();
        if (range != null) {
            List<Key> missing = new ArrayList<>();
            for (int y = range.top - AHEAD; y <= range.bottom + AHEAD; y++) {
                for (int x = range.left - AHEAD; x <= range.right + AHEAD; x++) {
                    Key key = new Key(x, y);
                    if (!front.tiles.containsKey(key) && !front.failed.contains(key)) {
                        missing.add(key);
                    }
                }
            }
            // All visible tiles come first, each group with the nearest one first.
            missing.sort(Comparator.<Key, Boolean>comparing(key -> !range.contains(key, 0))
                    .thenComparingDouble(range::distance));
            // Tiles ahead of time only as far as there is room for them.
            long room = Math.max(maxTiles, range.count()) - tileCount();
            for (Key key : missing) {
                if (jobs.size() >= room && !range.contains(key, 0)) {
                    break;
                }
                jobs.add(new Job<>(front, key));
            }
        }
        synchronized (this) {
            waiting.clear();
            jobs.stream().filter(job -> !running.contains(job)).forEach(waiting::add);
            notifyAll();
        }
    }

    private void place(List<Placed<I>> placed, Layer<I> layer, double centerX, double centerY, double scale,
                       int width, int height) {
        double stretch = scale / layer.scale;
        // Whole device pixels keep the tiles sharp and leave no seams between them.
        double originX = Math.rint(width / 2.0 - centerX * scale);
        double originY = Math.rint(height / 2.0 - centerY * scale);
        layer.tiles.forEach((key, image) -> {
            double left = Math.rint(originX + key.x * (double) TILE * stretch);
            double top = Math.rint(originY + key.y * (double) TILE * stretch);
            double right = Math.rint(originX + (key.x + 1) * (double) TILE * stretch);
            double bottom = Math.rint(originY + (key.y + 1) * (double) TILE * stretch);
            if (right > 0 && bottom > 0 && left < width && top < height) {
                placed.add(new Placed<>(image, left, top, right, bottom));
            }
        });
    }

    /** The number of tiles that are kept. */
    int tileCount() {
        return (front == null ? 0 : front.tiles.size()) + (back == null ? 0 : back.tiles.size());
    }

    /** Draws the next waiting tile, if there is one. */
    boolean drawNext() {
        Job<I> job;
        synchronized (this) {
            job = take();
        }
        if (job == null) {
            return false;
        }
        draw(job);
        return true;
    }

    private Job<I> take() {
        Job<I> job = closed ? null : waiting.poll();
        if (job != null) {
            running.add(job);
        }
        return job;
    }

    private void work() {
        while (true) {
            Job<I> job;
            synchronized (this) {
                while ((job = take()) == null) {
                    if (closed) {
                        return;
                    }
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
            draw(job);
        }
    }

    private void draw(Job<I> job) {
        BufferedImage picture = null;
        try {
            PixelArea area = new PixelArea(job.key.x * TILE, job.key.y * TILE, TILE, TILE, job.layer.scale);
            picture = renderer.apply(job.layer.content, area);
        } catch (RuntimeException e) {
            // Whatever goes wrong, the other tiles still have to be drawn.
            System.getLogger(TileScheduler.class.getName()).log(System.Logger.Level.WARNING, "Can't draw", e);
        } finally {
            // Also after an error, so that the tile counts as failed and isn't waited for.
            BufferedImage result = picture;
            userInterface.execute(() -> accept(job, result));
        }
    }

    private void accept(Job<I> job, BufferedImage picture) {
        synchronized (this) {
            running.remove(job);
            if (closed) {
                return;
            }
        }
        // A tile for a layer that is gone is thrown away.
        if (job.layer != front && job.layer != back) {
            return;
        }
        if (picture == null) {
            job.layer.failed.add(job.key);
        } else {
            job.layer.tiles.put(job.key, toImage.apply(picture));
        }
        onTile.run();
    }

    /** Stops the threads and forgets all tiles. */
    @Override
    public void close() {
        synchronized (this) {
            closed = true;
            waiting.clear();
            notifyAll();
        }
        front = null;
        back = null;
        for (Thread thread : threads) {
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
