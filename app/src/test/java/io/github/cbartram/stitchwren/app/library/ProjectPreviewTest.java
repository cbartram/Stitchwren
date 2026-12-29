// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectPreviewTest {
    @TempDir
    Path folder;

    private final Thumbnailer thumbnailer = new Thumbnailer(_ -> {
        throw new AssertionError("A project isn't read as a design");
    });

    private static StitchPlan plan() {
        return new StitchPlan(List.of(new StitchBlock(PecPalette.threads().get(5), List.of(
                new Command.Stitch(new Point(-10, -10)), new Command.Stitch(new Point(10, 10))))));
    }

    private Thumbnail card(byte[] content) throws IOException {
        return thumbnailer.draw(Files.write(folder.resolve("a.stitchwren"), content), 72);
    }

    private Thumbnail withPicture(byte[] picture) throws IOException {
        return card(ProjectFiles.encode(Document.EMPTY, picture));
    }

    private static String reason(Thumbnail thumbnail) {
        return ((Thumbnail.Broken) thumbnail).reason();
    }

    /** The start of a PNG that says it has this size. */
    private static byte[] header(int width, int height) {
        ByteBuffer chunk = ByteBuffer.allocate(17).put(new byte[] {'I', 'H', 'D', 'R'}).putInt(width).putInt(height)
                .put(new byte[] {8, 6, 0, 0, 0});
        CRC32 checksum = new CRC32();
        checksum.update(chunk.array());
        return ByteBuffer.allocate(33).put(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}).putInt(13)
                .put(chunk.array()).putInt((int) checksum.getValue()).array();
    }

    @Test
    void aProjectShowsItsPicture() throws IOException {
        Thumbnail card = withPicture(ProjectPreview.png(plan()));

        assertThat(card).isInstanceOfSatisfying(Thumbnail.Picture.class, picture -> {
            assertThat(picture.width()).isEqualTo(72);
            assertThat(picture.argb()).hasSize(72 * 72);
            assertThat(java.util.Arrays.stream(picture.argb()).distinct().count()).isGreaterThan(1);
        });
    }

    @Test
    void aPictureThatIsHugeDamagedOrMissingIsNotUnpacked() throws IOException {
        assertThat(reason(withPicture(header(50_000, 50_000)))).isEqualTo("Its picture is damaged.");
        assertThat(reason(withPicture(header(64, 64)))).isEqualTo("Its picture is damaged.");
        assertThat(reason(withPicture("GIF89a".getBytes()))).isEqualTo("Its picture is damaged.");
        assertThat(reason(withPicture(new byte[0]))).startsWith("No picture");
    }

    @Test
    void aDamagedOrNewerProjectLooksBroken() throws IOException {
        assertThat(reason(card("nonsense".getBytes()))).isEqualTo("Damaged, or not really a project.");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("document.json"));
            zip.write("{\"format\":\"stitchwren-project\",\"schemaVersion\":2}".getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        assertThat(reason(card(bytes.toByteArray()))).isEqualTo("Made by a newer Stitchwren.");
    }

    @Test
    void theLibraryFindsProjects() {
        assertThat(FolderScanner.isDesign("Work.STITCHWREN")).isTrue();
        assertThat(FolderScanner.isDesign("._Work.stitchwren")).isFalse();
    }
}
