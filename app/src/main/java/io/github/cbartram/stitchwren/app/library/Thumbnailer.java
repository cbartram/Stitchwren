// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import io.github.cbartram.stitchwren.app.model.DesignReader;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.NewerProjectException;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Draws the thumbnail of one design file. It never fails: a file that can't be shown gives the reason.
 *
 * <p>The picture doesn't depend on the theme of the app. Its fabric is light, medium or dark, whichever sets the
 * threads of the design apart best.
 */
public final class Thumbnailer {
    static final int[] FABRICS = {0xECEEF1, 0x8E939B, 0x2E3238};
    /** The margin on each side, as a part of the side of the picture. */
    private static final float MARGIN = 0.07f;

    private final DesignReader reader;

    public Thumbnailer(DesignReader reader) {
        this.reader = reader;
    }

    /** @param pixels the width and the height of the picture */
    public Thumbnail draw(Path file, int pixels) {
        try {
            if (CloudFiles.onlyOnline(file)) {
                return forNow("Only online. Open it to download it.");
            }
            long size = Files.size(file);
            if (size == 0) {
                return lasting("The file is empty.");
            }
            if (size > DesignFiles.MAX_FILE_SIZE) {
                return lasting("The file is too large to be a design.");
            }
            if (ProjectFiles.isProject(String.valueOf(file.getFileName()))) {
                return ProjectPreview.thumbnail(ProjectFiles.load(file), pixels);
            }
            StitchPlan plan = reader.read(file).plan();
            Optional<Bounds> bounds = plan.bounds();
            if (bounds.isEmpty()) {
                return lasting("The design has no stitches.");
            }
            PixelArea area;
            try {
                area = area(bounds.get(), pixels);
            } catch (IllegalArgumentException e) {
                return lasting("The design is too far from the hoop center.");
            }
            return picture(plan, area, fabric(plan.blocks()));
        } catch (NewerProjectException e) {
            return lasting("Made by a newer Stitchwren.");
        } catch (DesignFormatException e) {
            return lasting(ProjectFiles.isProject(String.valueOf(file.getFileName()))
                    ? "Damaged, or not really a project." : "Damaged, or not really a design.");
        } catch (NoSuchFileException e) {
            return forNow("The file isn't there.");
        } catch (AccessDeniedException e) {
            return forNow("The computer doesn't allow reading it.");
        } catch (FileSystemException e) {
            return forNow("The file can't be read. Another program may be using it.");
        } catch (IOException e) {
            return forNow("The file can't be read.");
        } catch (OutOfMemoryError e) {
            // What was being built for this one file is free again here.
            return lasting("The file needs more memory than there is.");
        } catch (RuntimeException e) {
            System.getLogger(Thumbnailer.class.getName())
                    .log(System.Logger.Level.ERROR, "Drawing " + file + " failed", e);
            return lasting("Stitchwren ran into a fault while reading it.");
        }
    }

    private static Thumbnail lasting(String reason) {
        return new Thumbnail.Broken(reason, true);
    }

    private static Thumbnail forNow(String reason) {
        return new Thumbnail.Broken(reason, false);
    }

    /** A small picture of a plan on the fabric that shows it best, or nothing when there is nothing to draw. */
    public static Optional<Thumbnail.Picture> small(StitchPlan plan, int pixels) {
        return plan.bounds().map(bounds -> picture(plan, area(bounds, pixels), fabric(plan.blocks())));
    }

    /** The design in the middle of a square picture, with a margin of fabric around it. */
    static PixelArea area(Bounds design, int pixels) {
        int inner = Math.max(1, pixels - 2 * Math.round(pixels * MARGIN));
        PixelArea fitted = PixelArea.fitting(design, inner, inner);
        int margin = (pixels - inner) / 2;
        return new PixelArea(fitted.left() - margin, fitted.top() - margin, pixels, pixels, fitted.pixelsPerMm());
    }

    static Thumbnail.Picture picture(StitchPlan plan, PixelArea area, int fabric) {
        RenderOptions options = new RenderOptions(fabric, Optional.empty(), false);
        BufferedImage image = PlanRenderer.render(PreparedPlan.of(plan), area, options);
        int width = image.getWidth();
        int height = image.getHeight();
        return new Thumbnail.Picture(width, height, image.getRGB(0, 0, width, height, null, 0, width));
    }

    /** The fabric on which the thread that is hardest to see stands out most. */
    static int fabric(List<StitchBlock> blocks) {
        int best = FABRICS[1];
        double bestContrast = 0;
        for (int fabric : FABRICS) {
            double contrast = blocks.stream()
                    .mapToDouble(block -> contrast(fabric, block.thread().rgb()))
                    .min().orElse(0);
            if (contrast > bestContrast) {
                best = fabric;
                bestContrast = contrast;
            }
        }
        return best;
    }

    private static double contrast(int first, int second) {
        double a = luminance(first) + 0.05;
        double b = luminance(second) + 0.05;
        return Math.max(a, b) / Math.min(a, b);
    }

    private static double luminance(int rgb) {
        return 0.2126 * linear(rgb >> 16 & 0xFF) + 0.7152 * linear(rgb >> 8 & 0xFF) + 0.0722 * linear(rgb & 0xFF);
    }

    private static double linear(int value) {
        double part = value / 255.0;
        return part <= 0.04045 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
    }
}
