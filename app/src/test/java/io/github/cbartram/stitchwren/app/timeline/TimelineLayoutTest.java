// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.timeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class TimelineLayoutTest {
    @Test
    void aPartIsAsWideAsItsShareOfTheStitches() {
        TimelineLayout layout = TimelineLayout.of(new int[] {100, 300}, 400, 10);

        assertThat(layout.end(0)).isEqualTo(100);
        assertThat(layout.start(1)).isEqualTo(100);
        assertThat(layout.end(1)).isEqualTo(400);
    }

    @Test
    void aSmallPartStaysWideEnoughToClickAndTheOthersShareTheRest() {
        TimelineLayout layout = TimelineLayout.of(new int[] {1, 999, 2000, 0}, 320, 10);

        assertThat(layout.end(0) - layout.start(0)).isEqualTo(10);
        assertThat(layout.end(3) - layout.start(3)).isEqualTo(10);
        assertThat(layout.end(1) - layout.start(1)).isCloseTo(300 * 999 / 2999.0, within(1e-9));
        assertThat(layout.end(3)).isEqualTo(320);
    }

    @Test
    void manyPartsShareEquallyAndNeverGetWiderThanTheBar() {
        int[] stitches = new int[300];
        Arrays.setAll(stitches, i -> i + 1);

        TimelineLayout layout = TimelineLayout.of(stitches, 600, 10);

        for (int i = 0; i < 300; i++) {
            assertThat(layout.end(i) - layout.start(i)).isCloseTo(2, within(1e-9));
            assertThat(layout.partAt(layout.start(i) + 1)).isEqualTo(i);
        }
        assertThat(layout.end(299)).isEqualTo(600);
    }

    @Test
    void saysWhichPartIsAtAPlace() {
        TimelineLayout layout = TimelineLayout.of(new int[] {100, 300}, 400, 10);

        assertThat(layout.partAt(-5)).isZero();
        assertThat(layout.partAt(99.9)).isZero();
        assertThat(layout.partAt(100)).isEqualTo(1);
        assertThat(layout.partAt(1000)).isEqualTo(1);
        assertThat(TimelineLayout.of(new int[0], 400, 10).partAt(3)).isEqualTo(-1);
        assertThat(TimelineLayout.of(new int[0], 400, 10).stitchAt(3)).isEqualTo(-1);
    }

    @Test
    void saysWhichStitchIsAtAPlaceAndWhereAStitchIs() {
        TimelineLayout layout = TimelineLayout.of(new int[] {1, 99, 200, 0}, 500, 40);

        assertThat(layout.stitches()).isEqualTo(300);
        assertThat(layout.stitchAt(0)).isZero();
        assertThat(layout.stitchAt(500)).isEqualTo(299);
        for (int stitch = 0; stitch < 300; stitch++) {
            assertThat(layout.stitchAt(layout.placeOf(stitch))).isEqualTo(stitch);
        }
    }

    @Test
    void whatIsDrawnOnWholePixelsIsWhatIsPicked() {
        int[] stitches = new int[300];
        Arrays.setAll(stitches, i -> 4 + i % 30);

        TimelineLayout layout = TimelineLayout.of(stitches, 885, 10).snapped(1.5);

        for (int part = 0; part < 300; part++) {
            assertThat(layout.start(part) * 1.5).isCloseTo(Math.rint(layout.start(part) * 1.5), within(1e-9));
            for (double place = layout.start(part); place < layout.end(part) - 1e-9; place += 1 / 6.0) {
                assertThat(layout.partAt(place)).isEqualTo(part);
            }
        }
    }

    @Test
    void theNumberOnAThreadOfBrothersChartCanBeRead() {
        for (ThreadColor thread : PecPalette.threads()) {
            int rgb = thread.rgb();
            assertThat(Contrast.ratio(rgb, Contrast.blackReadsBetter(rgb) ? 0 : 0xFFFFFF))
                    .as(thread.name()).isGreaterThanOrEqualTo(4.5);
        }
    }
    @Test
    void theHandleStandsInTheRoomOfTheLastSewnStitch() {
        TimelineLayout layout = TimelineLayout.of(new int[] {10, 1, 89}, 1000, 20);

        assertThat(layout.placeOfPosition(0)).isZero();
        assertThat(layout.placeOfPosition(10)).isBetween(layout.start(0), layout.end(0));
        assertThat(layout.placeOfPosition(11)).isBetween(layout.start(1), layout.end(1));
        assertThat(layout.placeOfPosition(100)).isEqualTo(1000);
        assertThat(layout.positionAt(-5)).isZero();
        assertThat(layout.positionAt(1000)).isEqualTo(100);
        assertThat(layout.positionAt(1005)).isEqualTo(100);
        for (int position = 0; position <= 100; position++) {
            assertThat(layout.positionAt(layout.placeOfPosition(position))).isEqualTo(position);
        }
    }

    @Test
    void thePartOfTheLastSewnStitchIsThePartBelowTheHandleAlsoWithHundredsOfParts() {
        int[] stitches = new int[300];
        for (int i = 0; i < stitches.length; i++) {
            stitches[i] = 4 + i % 30;
        }
        TimelineLayout layout = TimelineLayout.of(stitches, 1000, 10).snapped(1);

        for (int place = 1; place < 1000; place++) {
            int position = layout.positionAt(place);
            int part = 0;
            for (int before = 0; position > before + stitches[part]; part++) {
                before += stitches[part];
            }
            assertThat(part).as("at %d", place).isEqualTo(layout.partAt(place));
            assertThat(layout.partAt(layout.placeOfPosition(position))).isEqualTo(part);
        }
    }

    @Test
    void withoutStitchesTheHandleStaysAtTheStart() {
        TimelineLayout layout = TimelineLayout.of(new int[0], 500, 10);

        assertThat(layout.positionAt(250)).isZero();
        assertThat(layout.placeOfPosition(3)).isZero();
    }
}
