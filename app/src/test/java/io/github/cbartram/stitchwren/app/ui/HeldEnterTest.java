// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HeldEnterTest {
    private final HeldEnter enter = new HeldEnter();

    @Test
    void aHeldKeyCountsOnceUntilItIsLetGo() {
        assertThat(enter.pressed()).isFalse();
        assertThat(enter.pressed()).isTrue();
        enter.released();
        assertThat(enter.pressed()).isFalse();
    }

    @Test
    void afterAnotherDialogOnlyAPressThatIsStillDownIsARepeat() {
        // Closed with the mouse: the next Enter counts.
        enter.carriedOver(false);
        assertThat(enter.pressed()).isFalse();
        enter.released();

        enter.carriedOver(true);
        assertThat(enter.pressed()).isTrue();
    }
}
