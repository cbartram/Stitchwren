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

    /** A new order of sewing must not change which thread the machine shows for another. */
    @org.junit.jupiter.api.Test
    void theThreadOfThePresetGetsItWhicheverIsSewnFirst() throws Exception {
        ThreadColor brother = PecPalette.threads().get(19);
        ThreadColor madeira = new ThreadColor(brother.rgb(), "Black", "Madeira", "1000");
        ThreadColor other = new ThreadColor(brother.rgb(), "Black", "Isacord", "0020");
        ThreadColor renamed = new ThreadColor(0x010101, "My black", "Brother", brother.code());

        for (var order : java.util.List.of(java.util.List.of(brother, madeira, other),
                java.util.List.of(other, madeira, brother))) {
            var shown = PecPalette.assign(order);
            org.assertj.core.api.Assertions.assertThat(shown.get(brother)).isEqualTo(20);
            org.assertj.core.api.Assertions.assertThat(shown)
                    .isEqualTo(PecPalette.assign(java.util.List.of(madeira, brother, other)));
        }
        org.assertj.core.api.Assertions.assertThat(PecPalette.assign(java.util.List.of(madeira, renamed)).get(renamed))
                .isEqualTo(20);
    }
}
