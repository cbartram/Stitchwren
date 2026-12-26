// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.render.PixelArea;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Changes when thumbnails may look different, so that the app doesn't show old pictures. It holds the project version,
 * which covers changes to the readers and to the choice of fabric with every release, and sample pictures on every
 * fabric, which cover changes to the renderer at once.
 *
 * <p>The version stays the same for a long time during development. After changing a reader, or how the fabric is
 * picked, delete the thumbnail folder that {@link CacheFolder} names.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class RendererFingerprint {
    static String current() {
        return of(version(), Thumbnailer.FABRICS);
    }

    static String of(String version, int[] fabrics) {
        List<Command> commands = List.of(new Command.Stitch(new Point(-3, -3)), new Command.Stitch(new Point(3, 2)),
                new Command.Stitch(new Point(-2, 3)), new Command.Jump(new Point(2, -3)),
                new Command.Stitch(new Point(3, -2)));
        StitchPlan plan = new StitchPlan(List.of(
                new StitchBlock(new ThreadColor(0xC03040, "", "", ""), commands)));
        StringBuilder fingerprint = new StringBuilder(version);
        for (int fabric : fabrics) {
            // One scale with flat threads and one with shaded threads.
            for (int pixels : new int[]{24, 96}) {
                PixelArea area = PixelArea.fitting(plan.bounds().orElseThrow(), pixels, pixels);
                int[] picture = Thumbnailer.picture(plan, area, fabric).argb();
                fingerprint.append('-').append(Integer.toHexString(Arrays.hashCode(picture)));
            }
        }
        return fingerprint.toString();
    }

    static String version() {
        Properties properties = new Properties();
        try (InputStream in = RendererFingerprint.class.getResourceAsStream(
                "/io/github/cbartram/stitchwren/app/version.properties")) {
            properties.load(Objects.requireNonNull(in, "version.properties is missing"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties.getProperty("version");
    }
}
