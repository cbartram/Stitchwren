// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class TemplatePictureTest {
    @Test
    void theStitchesAreTheirRealDistanceApart() {
        StitchPlan plan = Designs.rectangle(-20, -10, 30, 25, 1);

        BufferedImage picture = TemplatePicture.render(plan, false);

        int left = picture.getWidth();
        int right = 0;
        int middle = picture.getHeight() / 2;
        for (int x = 0; x < picture.getWidth(); x++) {
            if ((picture.getRGB(x, middle) & 0xFFFFFF) != 0xFFFFFF) {
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
        }
        // 50 mm between the stitches and 0.4 mm of thread, at 300 pixels per inch.
        assertThat((right - left + 1) * 25.4 / 300).isBetween(50.2, 50.6);
    }

    @Test
    void paleAndVeryLightColorsStillShow() {
        assertThat(light(TemplatePicture.printedRgb(0xFFFFFF, false))).isBetween(150.0, 200.0);
        assertThat(light(TemplatePicture.printedRgb(0xFFFF00, true))).isLessThanOrEqualTo(200);
        assertThat(TemplatePicture.printedRgb(0x000000, false)).isZero();
        assertThat(light(TemplatePicture.printedRgb(0x000000, true))).isBetween(140.0, 170.0);
    }

    @Test
    void aHugeDesignDoesntFillTheMemory() {
        assertThat(TemplatePicture.area(new Bounds(-1000, -1000, 1000, 1000))
                .width()).isLessThanOrEqualTo(3001);
    }

    private static double light(int rgb) {
        return 0.299 * (rgb >> 16 & 0xFF) + 0.587 * (rgb >> 8 & 0xFF) + 0.114 * (rgb & 0xFF);
    }
}
