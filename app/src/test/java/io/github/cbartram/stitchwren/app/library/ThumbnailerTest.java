// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.cbartram.stitchwren.app.model.DesignReader;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThumbnailerTest {
    @TempDir
    Path temporary;

    private final Thumbnailer thumbnailer = new Thumbnailer(DesignFiles::read);

    private String reason(Thumbnailer by, Path file) {
        return assertInstanceOf(Thumbnail.Broken.class, by.draw(file, 80)).reason();
    }

    private Thumbnailer reading(StitchPlan plan) {
        return new Thumbnailer(_ -> new DecodedDesign(plan, "", List.of()));
    }

    @Test
    void drawsADesignAtTheAskedSize() throws IOException {
        Path file = Designs.write(temporary.resolve("a.pes"), 40);

        for (int pixels : new int[]{80, 160}) {
            var picture = assertInstanceOf(Thumbnail.Picture.class, thumbnailer.draw(file, pixels));
            assertEquals(pixels, picture.width());
            assertEquals(pixels * pixels, picture.argb().length);
            assertTrue(Arrays.stream(picture.argb()).distinct().count() > 1);
        }
    }

    @Test
    void theDesignKeepsAMarginFromTheEdge() throws IOException {
        Path file = Designs.write(temporary.resolve("a.pes"), 40);

        for (int pixels : new int[]{72, 144}) {
            var picture = assertInstanceOf(Thumbnail.Picture.class, thumbnailer.draw(file, pixels));
            int fabric = picture.argb()[0];
            int margin = pixels / 18;
            for (int y = 0; y < pixels; y++) {
                for (int x = 0; x < pixels; x++) {
                    if (x < margin || y < margin || x >= pixels - margin || y >= pixels - margin) {
                        assertEquals(fabric, picture.argb()[y * pixels + x], x + ", " + y);
                    }
                }
            }
        }
    }

    @Test
    void brokenAndEmptyFilesSayWhy() throws IOException {
        Path broken = Files.writeString(temporary.resolve("broken.pes"), "not a design at all");
        Path empty = Files.createFile(temporary.resolve("empty.dst"));

        assertEquals("Damaged, or not really a design.", reason(thumbnailer, broken));
        assertEquals("The file is empty.", reason(thumbnailer, empty));
        assertEquals("The file isn't there.", reason(thumbnailer, temporary.resolve("gone.pes")));
    }

    @Test
    void aHugeFileIsNotRead() throws IOException {
        Path huge = temporary.resolve("huge.pes");
        try (RandomAccessFile file = new RandomAccessFile(huge.toFile(), "rw")) {
            file.setLength(DesignFiles.MAX_FILE_SIZE + 1);
        }
        assertEquals("The file is too large to be a design.", reason(thumbnailer, huge));
    }

    @Test
    void designsThatCantBeDrawnSayWhy() throws IOException {
        Path file = Designs.write(temporary.resolve("a.pes"), 10);
        ThreadColor black = new ThreadColor(0, "", "", "");
        StitchPlan far = new StitchPlan(List.of(new StitchBlock(black,
                List.of(new Command.Stitch(new Point(1e12, 0)), new Command.Stitch(new Point(1e12 + 1, 0))))));
        DesignReader tooMuch = _ -> {
            throw new OutOfMemoryError("test");
        };

        assertEquals("The design has no stitches.", reason(reading(new StitchPlan(List.of())), file));
        assertEquals("The design is too far from the hoop center.", reason(reading(far), file));
        assertEquals("The file needs more memory than there is.", reason(new Thumbnailer(tooMuch), file));
    }

    @Test
    void aFileThatIsOnlyOnlineIsNotRead() throws IOException, InterruptedException {
        assertTrue(CloudFiles.onlyOnline(0x1000));
        assertTrue(CloudFiles.onlyOnline(0x40000));
        assertTrue(CloudFiles.onlyOnline(0x400020));
        assertFalse(CloudFiles.onlyOnline(0x20));
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        Path file = Designs.write(temporary.resolve("a.pes"), 10);
        new ProcessBuilder("attrib", "+O", file.toString()).start().waitFor();
        Thumbnailer mustNotRead = new Thumbnailer(_ -> {
            throw new AssertionError("read");
        });

        assertEquals(new Thumbnail.Broken("Only online. Open it to download it.", false), mustNotRead.draw(file, 40));
    }

    @Test
    void theFabricStandsOutFromTheThreads() {
        int light = 0xECEEF1;
        int dark = 0x2E3238;

        assertEquals(dark, Thumbnailer.fabric(Designs.square(10, 0xFFFFFF).blocks()));
        assertEquals(light, Thumbnailer.fabric(Designs.square(10, 0x000000).blocks()));
        List<StitchBlock> both = List.of(Designs.square(10, 0xFFFFFF).blocks().getFirst(),
                Designs.square(10, 0x000000).blocks().getFirst());
        assertEquals(0x8E939B, Thumbnailer.fabric(both));
    }
}
