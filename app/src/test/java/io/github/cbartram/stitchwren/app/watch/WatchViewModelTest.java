// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel.Direction;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

class WatchViewModelTest {
    private final SimpleObjectProperty<StitchPlan> plan = new SimpleObjectProperty<>(SewOrderTest.plan());
    private final SimpleObjectProperty<Object> document = new SimpleObjectProperty<>(new Object());
    private final WatchViewModel watch = new WatchViewModel(plan, document);

    @Test
    void aDesignOpensWithAllOfItShown() {
        assertThat(watch.position()).isEqualTo(100);
        assertThat(watch.watching()).isFalse();
    }

    @Test
    void theKeys() {
        press(KeyCode.LEFT, false, 99);
        press(KeyCode.LEFT, true, 0);
        press(KeyCode.RIGHT, false, 1);
        press(KeyCode.RIGHT, true, 100);
        press(KeyCode.HOME, false, 0);
        press(KeyCode.PAGE_DOWN, false, 10);
        press(KeyCode.PAGE_DOWN, false, 30);
        press(KeyCode.PAGE_UP, false, 10);
        press(KeyCode.END, false, 100);
        assertThat(watch.onKey(KeyCode.A, false)).isFalse();

        watch.onKey(KeyCode.SPACE, false);
        assertThat(watch.direction()).isEqualTo(Direction.FORWARD);
        assertThat(watch.position()).isZero();
        watch.onKey(KeyCode.SPACE, false);
        assertThat(watch.direction()).isEqualTo(Direction.STOPPED);
    }

    private void press(KeyCode key, boolean shift, int position) {
        assertThat(watch.onKey(key, shift)).isTrue();
        assertThat(watch.position()).as("after %s", key).isEqualTo(position);
    }

    @Test
    void afterEveryChangeTheWholeDesignIsShownAgain() {
        watch.moveTo(5);
        document.set(new Object());
        assertThat(watch.watching()).isFalse();

        watch.toggle(Direction.BACKWARD);
        plan.set(SewOrderTest.plan());
        assertThat(watch.watching()).isFalse();
        assertThat(watch.direction()).isEqualTo(Direction.STOPPED);
    }

    @Test
    void watchingLeavesThePlanAsItIs() {
        StitchPlan before = plan.get();

        watch.moveTo(5);

        assertThat(plan.get()).isSameAs(before);
        watch.showed(5);
        assertThat(watch.shows()).isEqualTo("Shows 5 of 100 stitches");
    }

    @Test
    void playingStopsAtTheEnd() {
        watch.toggle(Direction.FORWARD);
        watch.stopAtChangesProperty().set(false);

        watch.tick(10);

        assertThat(watch.position()).isEqualTo(100);
        assertThat(watch.direction()).isEqualTo(Direction.STOPPED);
    }

    @Test
    void aScreenReaderHearsThePositionWhenItStopsAndNotOnTheWay() {
        watch.speedProperty().set(Speed.SLOW);
        watch.stopAtChangesProperty().set(false);
        watch.toggle(Direction.FORWARD);
        watch.tick(0.1);
        watch.tick(0.1);
        assertThat(watch.restingProperty().get()).isEqualTo(100);
        watch.toggle(Direction.FORWARD);
        assertThat(watch.restingProperty().get()).isEqualTo(12);

        watch.dragTo(50);
        assertThat(watch.restingProperty().get()).isEqualTo(12);
        watch.rest();
        assertThat(watch.restingProperty().get()).isEqualTo(50);
    }

    @Test
    void theWordsFollowWhenThePictureIsThere() {
        watch.moveTo(5);
        assertThat(watch.shown()).isEqualTo(100);

        watch.showed(5);
        assertThat(watch.shown()).isEqualTo(5);

        watch.showAll();
        assertThat(watch.shown()).isEqualTo(100);
        watch.showed(5);
        assertThat(watch.shown()).isEqualTo(100);
    }

    @Test
    void whilePlayingOnlyAChangeOfThreadIsSaid() {
        List<String> heard = new ArrayList<>();
        watch.saidProperty().addListener((_, _, said) -> heard.add(said));
        watch.restingProperty().addListener((_, _, at) -> heard.add("at " + at));
        watch.speedProperty().set(Speed.SLOW);
        watch.stopAtChangesProperty().set(false);
        watch.moveTo(0);
        heard.clear();

        watch.toggle(Direction.FORWARD);
        for (int i = 0; i < 15; i++) {
            watch.tick(0.1);
        }

        assertThat(heard).containsExactly("Next thread: Blue", "Next thread: Red");
    }

    @Test
    void aDragWithShiftMovesOneStitchForEachPixel() {
        HandleDrag drag = new HandleDrag();

        assertThat(drag.to(300, false, 100, 1000, () -> 40)).isEqualTo(40);
        assertThat(drag.to(302, true, 40, 1000, () -> 90)).isEqualTo(40);
        assertThat(drag.to(305, true, 40, 1000, () -> 90)).isEqualTo(43);
        assertThat(drag.to(301, true, 43, 1000, () -> 90)).isEqualTo(39);
        // Letting go of Shift moves nothing until the mouse is released.
        assertThat(drag.to(301, false, 39, 1000, () -> 900)).isEqualTo(39);
        assertThat(drag.to(303, false, 39, 1000, () -> 900)).isEqualTo(41);
        drag.release();
        assertThat(drag.to(303, false, 41, 1000, () -> 900)).isEqualTo(900);
    }

    @Test
    void afterAShiftDragPastAnEndTurningAroundMovesAtOnce() {
        HandleDrag drag = new HandleDrag();

        drag.to(500, true, 99_990, 100_000, () -> 0);
        assertThat(drag.to(600, true, 99_990, 100_000, () -> 0)).isEqualTo(100_000);
        assertThat(drag.to(560, true, 100_000, 100_000, () -> 0)).isEqualTo(99_960);
        assertThat(drag.to(-200_000, true, 99_960, 100_000, () -> 0)).isZero();
        assertThat(drag.to(-199_990, true, 0, 100_000, () -> 0)).isEqualTo(10);
    }

    @Test
    void withoutADesignNothingHappens() {
        plan.set(null);

        assertThat(watch.onKey(KeyCode.SPACE, false)).isFalse();
        watch.toggle(Direction.FORWARD);

        assertThat(watch.direction()).isEqualTo(Direction.STOPPED);
        assertThat(watch.watching()).isFalse();
    }

    /** The clock of the test stands in for the one of the screen, at 60 pictures a second. */
    @Test
    void playingStopsForASecondAtEachThreadChangeByDefault() {
        int[] changes = watch.order().changes();
        watch.moveTo(0);
        watch.toggle(Direction.FORWARD);

        int[] stood = new int[changes.length];
        for (int picture = 0; picture < 100_000 && watch.direction() == Direction.FORWARD; picture++) {
            watch.tick(1.0 / 60);
            int at = Arrays.binarySearch(changes, watch.position());
            if (at >= 0) {
                stood[at]++;
            }
        }

        assertThat(changes).isNotEmpty();
        for (int pictures : stood) {
            assertThat(pictures).isBetween(60, 62);
        }
    }

    @Test
    void anEmptyLastPartPickedWhilePlayingDoesntStartOver() {
        StitchPlan sewn = SewOrderTest.plan();
        List<StitchBlock> blocks = new ArrayList<>(sewn.blocks());
        blocks.add(new StitchBlock(blocks.getFirst().thread(), List.of()));
        plan.set(new StitchPlan(blocks));
        int all = watch.stitches();
        watch.moveTo(5);
        watch.toggle(Direction.FORWARD);

        watch.toPart(blocks.size() - 1);

        assertThat(watch.position()).isEqualTo(all);
        assertThat(watch.direction()).isEqualTo(Direction.STOPPED);
    }
}
