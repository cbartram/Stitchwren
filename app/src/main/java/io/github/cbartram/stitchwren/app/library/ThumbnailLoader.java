// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Gets thumbnails from memory, from the cache or from the renderer. A few run at a time, and the one asked for last
 * comes first, so what is in view doesn't wait for what was scrolled past. Every method is called on the user
 * interface thread.
 */
public final class ThumbnailLoader {
    private static final int IN_MEMORY = 400;

    /** A thumbnail that was asked for. */
    public interface Request {
        /** Takes back the wish. Work that hasn't started is dropped. */
        void cancel();

        /**
         * Asks again when the answer was that the file can't be shown for now. Otherwise it does nothing. The
         * receiver then gets the new answer.
         */
        void retry();
    }

    private record Key(DesignFile design, int pixels) {
    }

    private final Thumbnailer thumbnailer;
    private final ThumbnailCache cache;
    private final Executor background;
    private final Executor userInterface;
    private final int parallel;
    private final Deque<Pending> waiting = new ArrayDeque<>();
    private final Map<Key, Thumbnail> memory = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Thumbnail> eldest) {
            return size() > IN_MEMORY;
        }
    };
    private int workers;

    /** @param parallel how many thumbnails are made at the same time, at most */
    public ThumbnailLoader(Thumbnailer thumbnailer, ThumbnailCache cache, Executor background,
                           Executor userInterface, int parallel) {
        this.thumbnailer = thumbnailer;
        this.cache = cache;
        this.background = background;
        this.userInterface = userInterface;
        this.parallel = parallel;
    }

    private final class Pending implements Request {
        private final Key key;
        private final Consumer<Thumbnail> receiver;
        private boolean cancelled;
        private boolean forNow;

        private Pending(Key key, Consumer<Thumbnail> receiver) {
            this.key = key;
            this.receiver = receiver;
        }

        @Override
        public void retry() {
            if (forNow && !cancelled) {
                forNow = false;
                enqueue(this);
            }
        }

        @Override
        public void cancel() {
            cancelled = true;
            synchronized (waiting) {
                waiting.remove(this);
            }
        }
    }

    /**
     * Gives the thumbnail to the receiver on the user interface thread, at once when it is in memory.
     */
    public Request request(DesignFile design, int pixels, Consumer<Thumbnail> receiver) {
        Key key = new Key(design, pixels);
        Pending pending = new Pending(key, receiver);
        Thumbnail known = memory.get(key);
        if (known != null) {
            receiver.accept(known);
            return pending;
        }
        enqueue(pending);
        return pending;
    }

    private void enqueue(Pending pending) {
        synchronized (waiting) {
            waiting.addFirst(pending);
            if (workers < parallel) {
                workers++;
                background.execute(this::work);
            }
        }
    }

    private void work() {
        boolean counted = true;
        try {
            while (true) {
                Pending next;
                synchronized (waiting) {
                    next = waiting.pollFirst();
                    if (next == null) {
                        workers--;
                        counted = false;
                        return;
                    }
                }
                Thumbnail thumbnail = make(next.key);
                userInterface.execute(() -> {
                    // What may work another time is tried again when it is next asked for.
                    next.forNow = thumbnail instanceof Thumbnail.Broken(_, boolean lasting) && !lasting;
                    if (!next.forNow) {
                        memory.put(next.key, thumbnail);
                    }
                    if (!next.cancelled) {
                        next.receiver.accept(thumbnail);
                    }
                });
            }
        } finally {
            if (counted) {
                synchronized (waiting) {
                    workers--;
                }
            }
        }
    }

    private Thumbnail make(Key key) {
        var kept = cache.load(key.design(), key.pixels());
        if (kept.isPresent()) {
            return kept.get();
        }
        Thumbnail drawn = thumbnailer.draw(key.design().file(), key.pixels());
        if (drawn instanceof Thumbnail.Picture picture) {
            cache.store(key.design(), key.pixels(), picture);
        }
        return drawn;
    }
}
