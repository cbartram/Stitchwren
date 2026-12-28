// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.wifi.Timeouts;
import org.junit.jupiter.api.Test;

class ExporterTest {
    @Test
    void waitsAtTheEndForAsLongAsASendCanTake() {
        assertThat(Exporter.LONGEST_SEND).isGreaterThan(Timeouts.DEFAULT.longestFromFirstByte());
    }
}
