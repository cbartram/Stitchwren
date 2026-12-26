// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThumbnailLoaderTest {
    @TempDir
    Path temporary;

    private final Deque<Runnable> workers = new ArrayDeque<>();
    private final List<String> read = new ArrayList<>();

    private ThumbnailLoader loader(int parallel) {
        Thumbnailer thumbnailer = new Thumbnailer(file -> {
            read.add(file.getFileName().toString());
            return new DecodedDesign(Designs.square(10, 0), "", List.of());
        });
        return new ThumbnailLoader(thumbnailer,
                new ThumbnailCache(temporary.resolve("cache"), ThumbnailCache.MAX_BYTES), workers::add, Runnable::run,
                parallel);
    }

    private DesignFile design(String name) throws IOException {
        Path file = Designs.write(temporary.resolve(name), 10);
        return new DesignFile(file, 1, 1);
    }

    @Test
    void startsAFewAtATimeAndTakesTheNewestFirstAndSkipsCancelled() throws IOException {
        ThumbnailLoader loader = loader(2);
        loader.request(design("first.pes"), 32, _ -> { });
        ThumbnailLoader.Request scrolledAway = loader.request(design("second.pes"), 32, _ -> { });
        loader.request(design("third.pes"), 32, _ -> { });
        loader.request(design("fourth.pes"), 32, _ -> { });
        assertEquals(2, workers.size());

        scrolledAway.cancel();
        workers.remove().run();

        assertEquals(List.of("fourth.pes", "third.pes", "first.pes"), read);
    }

    @Test
    void asksAgainOnlyForWhatMayWorkAnotherTime() throws IOException {
        DesignFile locked = design("locked.pes");
        DesignFile damaged = design("damaged.pes");
        ThumbnailLoader loader = new ThumbnailLoader(new Thumbnailer(file -> {
            read.add(file.getFileName().toString());
            if (file.equals(locked.file())) {
                throw new IOException("held by another program");
            }
            throw new DesignFormatException("junk", 0);
        }), new ThumbnailCache(temporary.resolve("cache"), ThumbnailCache.MAX_BYTES), Runnable::run, Runnable::run, 1);

        for (int i = 0; i < 2; i++) {
            loader.request(locked, 32, _ -> { });
            loader.request(damaged, 32, _ -> { });
        }

        assertEquals(List.of("locked.pes", "damaged.pes", "locked.pes"), read);
    }

    @Test
    void retryingGivesTheNewAnswerOnceTheCauseIsGone() throws IOException {
        DesignFile locked = design("locked.pes");
        boolean[] held = {true};
        ThumbnailLoader loader = new ThumbnailLoader(new Thumbnailer(file -> {
            if (held[0]) {
                throw new AccessDeniedException(file.toString());
            }
            return new DecodedDesign(Designs.square(10, 0), "", List.of());
        }), new ThumbnailCache(temporary.resolve("cache"), ThumbnailCache.MAX_BYTES), Runnable::run, Runnable::run, 1);
        List<Thumbnail> received = new ArrayList<>();

        ThumbnailLoader.Request request = loader.request(locked, 32, received::add);
        request.retry();
        held[0] = false;
        request.retry();
        request.retry();

        assertEquals(3, received.size());
        assertInstanceOf(Thumbnail.Broken.class, received.get(1));
        assertInstanceOf(Thumbnail.Picture.class, received.get(2));
    }

    @Test
    void aSecondStartTakesThePictureFromTheCache() throws IOException {
        DesignFile design = design("a.pes");
        loader(1).request(design, 32, _ -> { });
        workers.remove().run();
        List<Thumbnail> received = new ArrayList<>();

        loader(1).request(design, 32, received::add);
        workers.remove().run();

        assertEquals(1, read.size());
        assertEquals(1, received.size());
    }
}
