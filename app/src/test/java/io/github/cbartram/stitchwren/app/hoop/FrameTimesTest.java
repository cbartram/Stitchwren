// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FrameTimesTest {
    @Test
    void countsTheFramesThatTookTooLong() {
        FrameTimes times = new FrameTimes();
        for (int i = 0; i < 2000; i++) {
            times.add(i % 10 == 0 ? 40 : 10);
        }

        FrameTimes.Summary summary = times.summary();

        assertThat(summary.frames()).isEqualTo(2000);
        assertThat(summary.median()).isEqualTo(10);
        assertThat(summary.worst()).isEqualTo(40);
        assertThat(summary.latePercent()).isEqualTo(10);
    }

    @Test
    void hasNothingToSayWithoutFrames() {
        assertThat(new FrameTimes().summary().frames()).isZero();
    }
}
