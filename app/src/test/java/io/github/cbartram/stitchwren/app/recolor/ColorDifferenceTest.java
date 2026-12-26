// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ColorDifferenceTest {
    /** Pairs from the supplementary test data of Sharma, Wu and Dalal (2005). */
    @ParameterizedTest
    @CsvSource({
        "50, 2.6772, -79.7751, 50, 0, -82.7485, 2.0425",
        "50, -1.3802, -84.2814, 50, 0, -82.7485, 1.0000",
        "50, 0, 0, 50, -1, 2, 2.3669",
        "50, 2.49, -0.001, 50, -2.49, 0.0009, 7.1792",
        "50, 2.49, -0.001, 50, -2.49, 0.0011, 7.2195",
        "50, -0.001, 2.49, 50, 0.0009, -2.49, 4.8045",
        "50, 2.5, 0, 73, 25, -18, 27.1492",
        "50, 2.5, 0, 56, -27, -3, 31.9030",
        "60.2574, -34.0099, 36.2677, 60.4626, -34.1751, 39.4387, 1.2644",
        "2.0776, 0.0795, -1.1350, 0.9033, -0.0636, -0.5514, 0.9082"
    })
    void matchesThePublishedValues(double l1, double a1, double b1, double l2, double a2, double b2,
            double expected) {
        assertThat(ColorDifference.between(new double[] {l1, a1, b1}, new double[] {l2, a2, b2}))
                .isCloseTo(expected, within(0.00005));
    }

    @ParameterizedTest
    @CsvSource({"16777215, 100, 0, 0", "0, 0, 0, 0", "16711680, 53.24, 80.09, 67.20"})
    void readsColorsAsSrgb(int rgb, double lightness, double a, double b) {
        double[] lab = ColorDifference.lab(rgb);

        assertThat(lab[0]).isCloseTo(lightness, within(0.01));
        assertThat(lab[1]).isCloseTo(a, within(0.01));
        assertThat(lab[2]).isCloseTo(b, within(0.01));
    }
}
