// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import org.junit.jupiter.api.Test;

class PecPaletteShownTest {
    @Test
    void namesThePresetThatEachThreadGets() throws Exception {
        ThreadColor first = new ThreadColor(0x000000, "Black", "A", "1");
        ThreadColor second = new ThreadColor(0x000000, "Black", "B", "1");

        var shown = PecPalette.shownByMachine(List.of(first, second, first));

        assertThat(shown).hasSize(2);
        assertThat(shown.get(first).name()).isEqualTo("Black");
        assertThat(shown.get(second)).isNotEqualTo(shown.get(first));
    }
}
