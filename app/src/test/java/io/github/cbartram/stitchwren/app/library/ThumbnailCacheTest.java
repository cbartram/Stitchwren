// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThumbnailCacheTest {
    @TempDir
    Path temporary;

    private final DesignFile design = new DesignFile(Path.of("a.pes").toAbsolutePath(), 100, 5000);

    private static Thumbnail.Picture noise(int seed) {
        return new Thumbnail.Picture(16, 16, new Random(seed).ints(256).toArray());
    }

    private ThumbnailCache cache(String fingerprint) {
        return new ThumbnailCache(temporary, ThumbnailCache.MAX_BYTES, fingerprint);
    }

    @Test
    void keepsAPictureForTheNextStart() {
        cache("one").store(design, 16, noise(1));

        assertArrayEquals(noise(1).argb(), cache("one").load(design, 16).orElseThrow().argb());
    }

    @Test
    void aChangedFileOrANewRendererGetsANewPicture() {
        cache("one").store(design, 16, noise(1));

        assertTrue(cache("one").load(new DesignFile(design.file(), 101, 5000), 16).isEmpty());
        assertTrue(cache("one").load(new DesignFile(design.file(), 100, 6000), 16).isEmpty());
        assertTrue(cache("one").load(design, 32).isEmpty());
        assertTrue(cache("two").load(design, 16).isEmpty());
    }

    @Test
    void damagedAndForeignEntriesGiveNothing() throws IOException {
        ThumbnailCache cache = cache("one");
        cache.store(design, 16, noise(1));
        Path entry = cache.entry(design, 16);
        byte[] whole = Files.readAllBytes(entry);
        byte[] changed = whole.clone();
        changed[changed.length / 2] ^= 1;

        for (byte[] content : new byte[][]{Arrays.copyOf(whole, whole.length / 2), Arrays.copyOf(whole, 3),
                new byte[0], changed, "something else entirely, long enough".getBytes()}) {
            Files.write(entry, content);
            assertTrue(cache.load(design, 16).isEmpty());
        }
    }

    @Test
    void removesTheOldestOfItsOwnFilesAndNothingElse() throws IOException {
        ThumbnailCache writer = cache("one");
        DesignFile old = new DesignFile(design.file(), 1, 1);
        writer.store(old, 16, noise(1));
        Files.setLastModifiedTime(writer.entry(old, 16), FileTime.fromMillis(1000));
        Path foreign = Files.write(temporary.resolve("photo.jpg"), new byte[5000]);
        Path lookalike = Files.write(temporary.resolve("0".repeat(64) + ".thumb"), new byte[5000]);
        Path leftover = Files.write(temporary.resolve("stitchwren-thumbnail-123.tmp"), new byte[10]);
        Files.setLastModifiedTime(leftover, FileTime.fromMillis(1000));
        Files.setLastModifiedTime(foreign, FileTime.fromMillis(1));
        Files.setLastModifiedTime(lookalike, FileTime.fromMillis(1));

        ThumbnailCache small = new ThumbnailCache(temporary, 1500, "one");
        DesignFile recent = new DesignFile(design.file(), 2, 2);
        small.store(recent, 16, noise(2));

        assertFalse(Files.exists(writer.entry(old, 16)));
        assertTrue(small.load(recent, 16).isPresent());
        assertTrue(Files.exists(foreign));
        assertTrue(Files.exists(lookalike));
        assertFalse(Files.exists(leftover));
    }

    @Test
    void worksWhenTheFolderCantBeWritten() throws IOException {
        Path file = Files.writeString(temporary.resolve("in the way"), "x");
        ThumbnailCache cache = new ThumbnailCache(file, ThumbnailCache.MAX_BYTES, "one");

        cache.store(design, 16, noise(1));

        assertTrue(cache.load(design, 16).isEmpty());
    }

    @Test
    void leavesNoTemporaryFiles() throws IOException {
        cache("one").store(design, 16, noise(1));

        try (Stream<Path> files = Files.list(temporary)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void theFingerprintHoldsTheVersionAndEveryFabric() {
        int[] fabrics = Thumbnailer.FABRICS;
        String current = RendererFingerprint.current();

        assertEquals(current, RendererFingerprint.of(RendererFingerprint.version(), fabrics));
        assertTrue(RendererFingerprint.version().matches("\\d+\\.\\d+\\.\\d+"));
        assertNotEquals(current, RendererFingerprint.of("99.0.0", fabrics));
        for (int i = 0; i < fabrics.length; i++) {
            int[] changed = fabrics.clone();
            changed[i] ^= 0x10;
            assertNotEquals(current, RendererFingerprint.of(RendererFingerprint.version(), changed));
        }
    }

    @Test
    void twoWindowsCanUseTheSameFolderAtOnce() throws IOException {
        ThumbnailCache one = cache("one");
        ThumbnailCache two = cache("one");

        IntStream.range(0, 400).parallel().forEach(i -> {
            ThumbnailCache cache = i % 2 == 0 ? one : two;
            cache.store(design, 16, noise(1));
            cache.load(design, 16).ifPresent(picture -> assertArrayEquals(noise(1).argb(), picture.argb()));
        });

        assertTrue(one.load(design, 16).isPresent());
        try (Stream<Path> files = Files.list(temporary)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void usesTheCacheFolderOfEachSystem() {
        assertEquals(Path.of("home", "Library", "Caches", "Stitchwren", "thumbnails"),
                CacheFolder.of("Mac OS X", "home", Map.of()));
        assertEquals(Path.of("local", "Stitchwren", "Cache", "thumbnails"),
                CacheFolder.of("Windows 11", "home", Map.of("LOCALAPPDATA", "local")));
        assertEquals(Path.of("home", ".cache", "stitchwren", "thumbnails"),
                CacheFolder.of("Linux", "home", Map.of()));
    }
}
