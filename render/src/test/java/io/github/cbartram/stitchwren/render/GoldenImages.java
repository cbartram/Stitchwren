// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Compares pictures with the ones in {@code src/test/golden}. Look at new pictures before you commit them:
 * {@code ./gradlew :render:test -PupdateGoldenImages} writes them.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class GoldenImages {
    /** How much each color channel of a pixel may differ, out of 255. */
    private static final int TOLERANCE = 2;

    static void assertMatches(String name, BufferedImage actual) throws IOException {
        Path golden = Path.of(System.getProperty("golden.images"), name + ".png");
        if (Boolean.getBoolean("golden.update")) {
            write(golden, actual);
            return;
        }
        assertThat(golden).as("Write it with ./gradlew :render:test -PupdateGoldenImages").exists();
        BufferedImage expected = ImageIO.read(golden.toFile());
        assertThat(actual.getWidth()).as("width").isEqualTo(expected.getWidth());
        assertThat(actual.getHeight()).as("height").isEqualTo(expected.getHeight());

        BufferedImage difference = new BufferedImage(actual.getWidth(), actual.getHeight(), BufferedImage.TYPE_INT_RGB);
        int wrong = 0;
        for (int y = 0; y < actual.getHeight(); y++) {
            for (int x = 0; x < actual.getWidth(); x++) {
                if (difference(actual.getRGB(x, y), expected.getRGB(x, y)) > TOLERANCE) {
                    difference.setRGB(x, y, 0xFFFFFF);
                    wrong++;
                }
            }
        }
        if (wrong > 0) {
            Path failures = Path.of(System.getProperty("golden.failures"));
            write(failures.resolve(name + "-actual.png"), actual);
            write(failures.resolve(name + "-difference.png"), difference);
            fail("%s differs in %d pixels. See %s", name, wrong, failures);
        }
    }

    /** The largest difference between two colors in any channel. */
    static int difference(int rgb, int other) {
        return Math.max(Math.abs((rgb >> 16 & 0xFF) - (other >> 16 & 0xFF)),
                Math.max(Math.abs((rgb >> 8 & 0xFF) - (other >> 8 & 0xFF)), Math.abs((rgb & 0xFF) - (other & 0xFF))));
    }

    private static void write(Path file, BufferedImage image) throws IOException {
        Files.createDirectories(file.getParent());
        ImageIO.write(image, "png", file.toFile());
    }
}
