// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Bounds;
import org.junit.jupiter.api.Test;

class PixelAreaTest {
    @Test
    void coveringRoundsOutwardsToWholePixels() {
        assertThat(PixelArea.covering(new Bounds(-55, -55, 55, 55), 2))
                .isEqualTo(new PixelArea(-110, -110, 220, 220, 2));
        assertThat(PixelArea.covering(new Bounds(-0.3, 0.3, 0.6, 1), 2))
                .isEqualTo(new PixelArea(-1, 0, 3, 2, 2));
        assertThat(PixelArea.covering(new Bounds(5, 5, 5, 5), 2)).isEqualTo(new PixelArea(10, 10, 1, 1, 2));
    }

    @Test
    void fittingCentersTheDesignWithItsThread() {
        PixelArea area = PixelArea.fitting(new Bounds(10, 10, 29.6, 14.6), 100, 100);

        assertThat(area.width()).isEqualTo(100);
        assertThat(area.height()).isEqualTo(100);
        assertThat(area.pixelsPerMm()).isCloseTo(5, within(1e-9));
        assertThat(area.left()).isEqualTo(49);
        assertThat(area.top()).isEqualTo(12);
    }

    @Test
    void fittingWorksForASingleNeedleHole() {
        assertThat(PixelArea.fitting(new Bounds(3, 3, 3, 3), 64, 48).pixelsPerMm()).isFinite().isPositive();
    }

    @Test
    void refusesDesignsTooFarAwayInsteadOfDrawingAnotherPlace() {
        Bounds far = new Bounds(3e8, 0, 3e8 + 1, 1);

        assertThatThrownBy(() -> PixelArea.fitting(far, 256, 256)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PixelArea.covering(far, 10)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesPicturesWithoutPixelsOrScale() {
        assertThatThrownBy(() -> new PixelArea(0, 0, 0, 5, 1)).isInstanceOf(IllegalArgumentException.class);
        for (double scale : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThatThrownBy(() -> new PixelArea(0, 0, 5, 5, scale)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
