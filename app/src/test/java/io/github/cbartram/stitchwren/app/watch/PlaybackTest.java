// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PlaybackTest {
    private static final int[] NONE = {};

    @Test
    void itGoesByTheTimeThatPassed() {
        Playback slow = new Playback(true, 0);
        Playback fast = new Playback(true, 0);

        for (int i = 0; i < 60; i++) {
            fast.advance(1.0 / 60, 600, NONE, 10_000);
        }
        slow.advance(0.5, 600, NONE, 10_000);
        slow.advance(0.5, 600, NONE, 10_000);

        assertThat(slow.position()).isEqualTo(600);
        assertThat(fast.position()).isBetween(599, 600);
    }

    @Test
    void partsOfAStitchAddUp() {
        Playback playing = new Playback(true, 0);

        for (int i = 0; i < 16; i++) {
            playing.advance(0.125, 4, NONE, 100);
        }

        assertThat(playing.position()).isEqualTo(8);
    }

    @Test
    void itStopsForASecondAtAThreadChange() {
        Playback playing = new Playback(true, 0);
        int[] changes = {100};

        assertThat(playing.advance(1.5, 100, changes, 1000)).isEqualTo(100);
        assertThat(playing.advance(0.25, 100, changes, 1000)).isEqualTo(100);
        assertThat(playing.advance(0.75, 100, changes, 1000)).isEqualTo(150);
    }

    @Test
    void aLateComputerIsNoSlower() {
        Playback late = new Playback(true, 0);

        // One second to the change, one of standing there, and two more.
        assertThat(late.advance(4, 100, new int[] {100}, 1000)).isEqualTo(300);
    }

    @Test
    void backwardItStopsAtTheSameChangesAndAtTheStart() {
        Playback playing = new Playback(false, 250);
        int[] changes = {100, 200};

        assertThat(playing.advance(1, 100, changes, 250)).isEqualTo(200);
        assertThat(playing.advance(1, 100, changes, 250)).isEqualTo(150);
        assertThat(playing.advance(60, 100, changes, 250)).isZero();
    }

    @Test
    void itStopsAtTheEnd() {
        assertThat(new Playback(true, 90).advance(60, 100, NONE, 100)).isEqualTo(100);
    }

    @Test
    void theSlowestShowsSingleStitchesAndTheFastestALargeDesignInUnderAMinute() {
        assertThat(Speed.SINGLE.rate(100_000)).isLessThan(10);
        assertThat(100_000 / Speed.VERY_FAST.rate(100_000)).isLessThan(60);
    }
}
