// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** The picture that a project carries: drawn when it is saved, and shown in the library. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ProjectPreview {
    static final int SIDE = 256;
    /** A picture that says it is larger than this is never unpacked. */
    static final int MAX_SIDE = 1024;

    /** The design as a PNG, or nothing when there is nothing to draw. */
    public static byte[] png(StitchPlan plan) throws IOException {
        Optional<Bounds> bounds = plan.bounds();
        if (bounds.isEmpty()) {
            return new byte[0];
        }
        Thumbnail.Picture picture;
        try {
            picture = Thumbnailer.picture(plan, Thumbnailer.area(bounds.get(), SIDE),
                    Thumbnailer.fabric(plan.blocks()));
        } catch (IllegalArgumentException e) {
            // Too far from the hoop center to be drawn. The project is saved all the same.
            return new byte[0];
        }
        BufferedImage image = new BufferedImage(picture.width(), picture.height(), BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, picture.width(), picture.height(), picture.argb(), 0, picture.width());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            ImageIO.write(image, "png", out);
        }
        return bytes.toByteArray();
    }

    /** The card of a project file. Only its picture is read, not its designs. */
    static Thumbnail thumbnail(byte[] project, int pixels) throws DesignFormatException {
        Optional<byte[]> preview = ProjectFiles.preview(project);
        if (preview.isEmpty()) {
            return new Thumbnail.Broken("No picture. Open it to see it.", true);
        }
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(preview.get()))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) {
                    return damaged();
                }
                return scaled(reader.read(0), pixels);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return damaged();
        }
    }

    private static Thumbnail damaged() {
        return new Thumbnail.Broken("Its picture is damaged.", true);
    }

    private static Thumbnail.Picture scaled(BufferedImage source, int pixels) {
        double scale = Math.min((double) pixels / source.getWidth(), (double) pixels / source.getHeight());
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage target = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, (pixels - width) / 2, (pixels - height) / 2, width, height, null);
        } finally {
            graphics.dispose();
        }
        return new Thumbnail.Picture(pixels, pixels, target.getRGB(0, 0, pixels, pixels, null, 0, pixels));
    }
}
