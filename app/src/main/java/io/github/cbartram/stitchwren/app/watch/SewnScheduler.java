// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import io.github.cbartram.stitchwren.render.SewnBlock;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Draws the hoop as it looks part way through sewing, on threads of its own, in blocks on the grid of its scale. Only
 * what was asked for last is drawn, and a frame holds all blocks of the view, so that it is never half done. A block
 * that looks the same as in the frame before comes with the same array of pixels.
 *
 * <p>The kept pictures of the blocks take at most {@link #MOST_KEPT} bytes. Blocks out of view are forgotten first.
 */
public final class SewnScheduler implements AutoCloseable {
    static final long MOST_KEPT = 192L * 1024 * 1024;
    /** How many blocks are remembered for each one in view. */
    private static final int BLOCKS_PER_VISIBLE = 3;

    /**
     * How the picture looks, apart from where the view is and how far the design is sewn.
     *
     * @param scale device pixels per millimeter
     */
    public record Look(StitchPlan plan, double scale, Bounds field, int fabric, boolean flat) {
        /** The width and height of a block, in pixels. */
        public int blockSize() {
            return SewnBlock.sizeFor(scale);
        }
    }

    /**
     * @param centerX  the position at the middle of the canvas, in millimeters
     * @param width    of the canvas, in device pixels
     * @param stitches how many are sewn
     */
    public record Request(Look look, double centerX, double centerY, int width, int height, int stitches) {
    }

    /** One block of a frame, at its place on the grid. Its pixels never change. */
    public record Block(int x, int y, int[] pixels) {
    }

    public record Frame(Look look, int stitches, List<Block> blocks) {
    }

    private record Key(int x, int y) {
    }

    private static final class Slot {
        private final SewnBlock block;
        private int touched = -1;
        private int[] pixels;

        private Slot(SewnBlock block) {
            this.block = block;
        }
    }

    private final Executor userInterface;
    private final Consumer<Frame> onFrame;
    private final Runnable onFailure;
    private final Runnable beforeDraw;
    private final ForkJoinPool pool;
    private final Thread thread;
    /** Guarded by this, as is closed. */
    private Request wanted;
    private volatile boolean closed;
    private final Map<Key, Slot> slots = new LinkedHashMap<>(16, 0.75f, true);
    private final AtomicLong keptBytes = new AtomicLong();
    private Look look;
    private PreparedPlan prepared;
    private StitchPlan preparedFrom;

    /**
     * @param userInterface runs work on the user interface thread
     * @param onFrame       takes a frame, on that thread
     * @param onFailure     is told, on that thread, when a frame couldn't be drawn
     * @param beforeDraw    runs on the painting thread before each frame. A test makes it fail or wait
     */
    public SewnScheduler(Executor userInterface, Consumer<Frame> onFrame, Runnable onFailure, Runnable beforeDraw) {
        this(userInterface, onFrame, onFailure, beforeDraw,
                Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
    }

    /** For a test or a measurement, which hears of no failure. */
    SewnScheduler(Executor userInterface, Consumer<Frame> onFrame) {
        this(userInterface, onFrame, () -> { }, () -> { });
    }

    SewnScheduler(Executor userInterface, Consumer<Frame> onFrame, int threads) {
        this(userInterface, onFrame, () -> { }, () -> { }, threads);
    }

    private SewnScheduler(Executor userInterface, Consumer<Frame> onFrame, Runnable onFailure, Runnable beforeDraw,
                          int threads) {
        this.userInterface = userInterface;
        this.onFrame = onFrame;
        this.onFailure = onFailure;
        this.beforeDraw = beforeDraw;
        this.pool = new ForkJoinPool(threads);
        this.thread = new Thread(this::work, "watch painter");
        thread.setDaemon(true);
        thread.start();
    }

    /** Asks for a frame. A request that wasn't drawn yet is replaced. */
    public synchronized void request(Request request) {
        wanted = request;
        notifyAll();
    }

    private void work() {
        while (true) {
            Request request;
            synchronized (this) {
                while (wanted == null && !closed) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (closed) {
                    return;
                }
                request = wanted;
                wanted = null;
            }
            try {
                beforeDraw.run();
                Frame frame = draw(request);
                deliver(() -> onFrame.accept(frame));
            } catch (RuntimeException | Error e) {
                // Also when memory runs out: a picture that stays while the numbers go on would mislead.
                if (!closed) {
                    look = null;
                    slots.clear();
                    keptBytes.set(0);
                    System.getLogger(SewnScheduler.class.getName()).log(System.Logger.Level.WARNING, "Can't draw", e);
                    deliver(onFailure);
                }
            }
        }
    }

    private void deliver(Runnable work) {
        userInterface.execute(() -> {
            if (!closed) {
                work.run();
            }
        });
    }

    /** Draws a frame at once. Only for the thread of this class, or for a test or a measurement without it. */
    Frame draw(Request request) {
        if (look == null || look.plan() != request.look().plan() || !look.equals(request.look())) {
            look = request.look();
            slots.clear();
            keptBytes.set(0);
        }
        if (preparedFrom != look.plan()) {
            preparedFrom = look.plan();
            prepared = PreparedPlan.of(preparedFrom);
        }
        int size = look.blockSize();
        double middleX = request.centerX() * look.scale();
        double middleY = request.centerY() * look.scale();
        int left = (int) Math.floor((middleX - request.width() / 2.0 - 1) / size);
        int top = (int) Math.floor((middleY - request.height() / 2.0 - 1) / size);
        int right = (int) Math.floor((middleX + request.width() / 2.0) / size);
        int bottom = (int) Math.floor((middleY + request.height() / 2.0) / size);
        List<Key> keys = new ArrayList<>();
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                keys.add(new Key(x, y));
            }
        }
        List<Key> missing = keys.stream().filter(key -> slots.get(key) == null).toList();
        RenderOptions options = new RenderOptions(look.fabric(), Optional.of(look.field()), false, look.flat());
        List<Slot> made = pool.submit(() -> missing.parallelStream()
                .map(key -> new Slot(new SewnBlock(prepared,
                        new PixelArea(key.x() * size, key.y() * size, size, size, look.scale()), options)))
                .toList()).join();
        for (int i = 0; i < missing.size(); i++) {
            slots.put(missing.get(i), made.get(i));
        }
        int pieces = prepared.piecesWithin(request.stitches());
        List<Slot> visible = keys.stream().map(slots::get).toList();
        List<Slot> changed = visible.stream().filter(slot -> slot.block.touchedBy(pieces) != slot.touched).toList();
        pool.submit(() -> changed.parallelStream().forEach(slot -> {
            long before = slot.block.keptBytes();
            int[] pixels = new int[size * size];
            slot.block.draw(pieces, pixels, keptBytes.get() < MOST_KEPT);
            keptBytes.addAndGet(slot.block.keptBytes() - before);
            slot.pixels = pixels;
            slot.touched = slot.block.touchedBy(pieces);
        })).join();
        forget(keys.size() * BLOCKS_PER_VISIBLE, keys.size());
        List<Block> blocks = new ArrayList<>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            blocks.add(new Block(keys.get(i).x(), keys.get(i).y(), visible.get(i).pixels));
        }
        return new Frame(look, request.stitches(), blocks);
    }

    /** Drops the blocks that were in view longest ago. Those in view now were just used, so they are last. */
    private void forget(int most, int visible) {
        Iterator<Slot> oldest = slots.values().iterator();
        while (slots.size() > visible && (slots.size() > most || keptBytes.get() >= MOST_KEPT)) {
            keptBytes.addAndGet(-oldest.next().block.keptBytes());
            oldest.remove();
        }
    }

    long keptBytes() {
        return keptBytes.get();
    }

    /** Stops the threads, without waiting for them: what they are at is thrown away. */
    @Override
    public void close() {
        synchronized (this) {
            closed = true;
            wanted = null;
            notifyAll();
        }
        pool.shutdown();
    }
}
