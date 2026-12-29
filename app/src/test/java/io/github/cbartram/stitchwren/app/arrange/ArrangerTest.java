// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.block;
import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.ids;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.app.arrange.Arranger.Button;
import io.github.cbartram.stitchwren.app.arrange.Arranger.Modifiers;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Handle;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** At 10 pixels to a millimeter, with the middle of the canvas at the hoop center. */
class ArrangerTest {
    private static final HoopView VIEW = new HoopView(0, 0, 10);
    private static final Modifiers SHIFT = new Modifiers(true, false, false);
    private static final Modifiers SHORTCUT = new Modifiers(false, true, false);
    private static final Modifiers ALT = new Modifiers(false, false, true);

    private DesignViewModel designs;
    private Arranger arranger;
    private ObjectId first;
    private ObjectId second;

    @BeforeEach
    void twoDesigns() {
        // The first is 20 x 10 mm in the middle. The second is 10 x 10 mm, 40 mm to the right.
        designs = TestDesigns.open(block(20, 10), block(10, 10));
        first = ids(designs).get(0);
        second = ids(designs).get(1);
        designs.transform("Place", Map.of(second, new Transform(40_000, 0, 0, false, 1)));
        Outlines outlines = new Outlines(designs, Runnable::run, Runnable::run);
        arranger = new Arranger(designs, outlines,
                new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)));
    }

    private Set<ObjectId> picked() {
        return designs.pickedDesignsProperty().get();
    }

    private Transform transform(ObjectId id) {
        return designs.documentProperty().get().object(id).orElseThrow().transform();
    }

    private void click(double xMm, double yMm, Modifiers modifiers) {
        arranger.press(xMm * 10, yMm * 10, VIEW, Button.PRIMARY, false);
        arranger.release(xMm * 10, yMm * 10, VIEW, modifiers);
    }

    private void drag(double fromX, double fromY, double toX, double toY, Modifiers modifiers) {
        arranger.press(fromX * 10, fromY * 10, VIEW, Button.PRIMARY, false);
        arranger.drag(toX * 10, toY * 10, VIEW, modifiers);
        arranger.release(toX * 10, toY * 10, VIEW, modifiers);
    }

    private String undoName() {
        return designs.undoNameProperty().get();
    }

    @Test
    void aClickPicksAndAClickBesidePicksNothing() {
        designs.pickDesigns(List.of());
        click(2, 0, Modifiers.NONE);
        assertThat(picked()).containsExactly(first);
        click(40, 0, Modifiers.NONE);
        assertThat(picked()).containsExactly(second);
        click(0, 40, Modifiers.NONE);
        assertThat(picked()).isEmpty();
    }

    @Test
    void shiftAndShortcutAddAndTakeAway() {
        designs.pickDesigns(List.of());
        click(0, 0, Modifiers.NONE);
        click(40, 0, SHIFT);
        assertThat(picked()).containsExactlyInAnyOrder(first, second);
        click(0, 0, SHORTCUT);
        assertThat(picked()).containsExactly(second);
        click(0, 40, SHIFT);
        assertThat(picked()).containsExactly(second);
    }

    @Test
    void anotherClickAtTheSamePlaceGoesToTheDesignBelow() {
        designs.transform("Place", Map.of(second, Transform.IDENTITY));
        designs.pickDesigns(List.of());
        click(0, 0, Modifiers.NONE);
        assertThat(picked()).containsExactly(second);
        click(0, 0, Modifiers.NONE);
        assertThat(picked()).containsExactly(first);
        click(0, 0, Modifiers.NONE);
        assertThat(picked()).containsExactly(second);
    }

    @Test
    void aDragOnADesignThatIsNotPickedMovesTheViewOnly() {
        designs.pickDesigns(List.of());
        String before = undoName();
        arranger.press(0, 0, VIEW, Button.PRIMARY, false);
        assertThat(arranger.drag(30, 20, VIEW, Modifiers.NONE)).contains(new Arranger.Pan(30, 20));
        assertThat(arranger.drag(35, 20, VIEW, Modifiers.NONE)).contains(new Arranger.Pan(5, 0));
        arranger.release(35, 20, VIEW, Modifiers.NONE);
        assertThat(picked()).isEmpty();
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
        assertThat(undoName()).isEqualTo(before);
    }

    @Test
    void theMiddleButtonAndTheSpaceBarMoveTheViewOverAPickedDesign() {
        designs.pickDesigns(List.of(first));
        arranger.press(0, 0, VIEW, Button.MIDDLE, false);
        assertThat(arranger.drag(30, 0, VIEW, Modifiers.NONE)).isPresent();
        arranger.release(30, 0, VIEW, Modifiers.NONE);
        arranger.press(0, 0, VIEW, Button.PRIMARY, true);
        assertThat(arranger.drag(30, 0, VIEW, Modifiers.NONE)).isPresent();
        arranger.release(30, 0, VIEW, Modifiers.NONE);
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
    }

    @Test
    void aFewPixelsAreNoDrag() {
        designs.pickDesigns(List.of(first));
        String before = undoName();
        arranger.press(0, 0, VIEW, Button.PRIMARY, false);
        arranger.drag(3, 2, VIEW, Modifiers.NONE);
        assertThat(arranger.live()).isEmpty();
        arranger.release(3, 2, VIEW, Modifiers.NONE);
        assertThat(undoName()).isEqualTo(before);
    }

    @Test
    void aMoveChangesNothingUntilItEndsAndIsOneStep() {
        designs.pickDesigns(List.of(first));
        arranger.press(0, 0, VIEW, Button.PRIMARY, false);
        arranger.drag(100, 120, VIEW, SHORTCUT);
        arranger.drag(130, 170, VIEW, SHORTCUT);
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
        assertThat(arranger.frames(VIEW).getFirst().box().middle()).isEqualTo(new Point(13, 17));
        arranger.release(130, 170, VIEW, SHORTCUT);

        assertThat(transform(first).x()).isEqualTo(13);
        assertThat(transform(first).y()).isEqualTo(17);
        assertThat(undoName()).isEqualTo("Move design");
        designs.undo();
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
    }

    @Test
    void aMoveSnapsWithinEightPixelsAndShortcutTurnsThatOff() {
        designs.pickDesigns(List.of(first));
        arranger.press(0, 0, VIEW, Button.PRIMARY, false);
        arranger.drag(100, 5, VIEW, Modifiers.NONE);
        assertThat(arranger.live().orElseThrow().guides()).isNotEmpty();
        assertThat(arranger.live().orElseThrow().transforms().get(first).y()).isZero();
        arranger.modifiers(VIEW, SHORTCUT);
        assertThat(arranger.live().orElseThrow().guides()).isEmpty();
        assertThat(arranger.live().orElseThrow().transforms().get(first).y()).isEqualTo(0.5);
    }

    @Test
    void shiftKeepsAMoveStraight() {
        designs.pickDesigns(List.of(first));
        drag(0, 0, 13, 6, new Modifiers(true, true, false));
        assertThat(transform(first).x()).isEqualTo(13);
        assertThat(transform(first).y()).isZero();
    }

    @Test
    void severalMoveTogetherAndHaveNoHandles() {
        designs.pickDesigns(List.of(first, second));
        assertThat(arranger.hasHandles()).isFalse();
        drag(10, 5, 10, 25, SHORTCUT);
        assertThat(transform(first).y()).isEqualTo(20);
        assertThat(transform(second).y()).isEqualTo(20);
        assertThat(undoName()).isEqualTo("Move designs");
    }

    @Test
    void aCornerResizesAndAltKeepsTheMiddle() {
        designs.pickDesigns(List.of(first));
        drag(10, 5, 20, 10, ALT);
        assertThat(transform(first).scale()).isCloseTo(2, within(0.01));
        assertThat(transform(first).x()).isZero();
        assertThat(undoName()).isEqualTo("Resize design");
    }

    @Test
    void theTurningHandleTurnsAndShiftSteps() {
        designs.pickDesigns(List.of(first));
        Point turn = arranger.frames(VIEW).getFirst().box().at(Handle.TURN);
        drag(turn.x(), turn.y(), 20, 1, SHIFT);
        assertThat(transform(first).degrees()).isEqualTo(90);
        assertThat(undoName()).isEqualTo("Turn design");
    }

    @Test
    void aSmallDesignIsMovedBetweenItsHandles() {
        designs.transform("Small", Map.of(first, new Transform(0, 0, 0, false, 0.2)));
        designs.pickDesigns(List.of(first));
        HoopView far = new HoopView(0, 0, 2);
        assertThat(arranger.cursor(0, 0, far, false)).isEqualTo(HoopCursor.MOVE);
        assertThat(arranger.cursor(12, 12, far, false)).isEqualTo(HoopCursor.MOVE);
        assertThat(arranger.cursor(24, 24, far, false)).isEqualTo(HoopCursor.RESIZE_FALLING);
        assertThat(arranger.cursor(24, 0, far, false)).isEqualTo(HoopCursor.RESIZE_ACROSS);
        assertThat(arranger.cursor(0, -50, far, false)).isEqualTo(HoopCursor.TURN);
        assertThat(arranger.cursor(80, 80, far, false)).isEqualTo(HoopCursor.DEFAULT);
        assertThat(arranger.cursor(0, 0, far, true)).isEqualTo(HoopCursor.PAN_READY);
    }

    @Test
    void escapeDuringADragLeavesNoStep() {
        designs.pickDesigns(List.of(first));
        String before = undoName();
        arranger.press(0, 0, VIEW, Button.PRIMARY, false);
        arranger.drag(200, 0, VIEW, Modifiers.NONE);
        arranger.cancel();
        arranger.drag(250, 0, VIEW, Modifiers.NONE);
        arranger.release(250, 0, VIEW, Modifiers.NONE);
        assertThat(arranger.live()).isEmpty();
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
        assertThat(undoName()).isEqualTo(before);
        assertThat(picked()).containsExactly(first);
    }

    @Test
    void aChangeFromElsewhereEndsADragWithoutUndoingIt() {
        designs.pickDesigns(List.of(first));
        arranger.press(0, 0, VIEW, Button.PRIMARY, false);
        arranger.drag(200, 0, VIEW, Modifiers.NONE);
        designs.takeOut(List.of(second));
        assertThat(arranger.live()).isEmpty();
        arranger.release(200, 0, VIEW, Modifiers.NONE);
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
        assertThat(undoName()).isEqualTo("Take out design");
    }

    @Test
    void aDesignThatLeavesTheFieldIsSaidToBeOutsideAtOnce() {
        designs.pickDesigns(List.of(first));
        arranger.press(0, 0, VIEW, Button.PRIMARY, false);
        arranger.drag(3000, 0, VIEW, Modifiers.NONE);
        assertThat(arranger.live().orElseThrow().outside()).containsExactly(first);
        assertThat(arranger.frames(VIEW).getFirst().outside()).isTrue();
        assertThat(Announcement.outside(List.of("rose"))).isEqualTo("rose is outside of the sewing field");
    }

    @Test
    void arrowsMoveByOneTenOrATenthAndHeldKeysAreOneStep() {
        designs.pickDesigns(List.of(first));
        assertThat(arranger.key(KeyCode.RIGHT, Modifiers.NONE)).isTrue();
        arranger.key(KeyCode.RIGHT, Modifiers.NONE);
        arranger.key(KeyCode.DOWN, SHIFT);
        arranger.key(KeyCode.LEFT, ALT);
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
        arranger.commit();
        assertThat(transform(first).x()).isEqualTo(1.9);
        assertThat(transform(first).y()).isEqualTo(10);
        designs.undo();
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
    }

    @Test
    void theKeysLeaveArrowsForTheViewAndShortcutsForTheMenu() {
        designs.pickDesigns(List.of());
        assertThat(arranger.key(KeyCode.LEFT, Modifiers.NONE)).isFalse();
        assertThat(arranger.key(KeyCode.TAB, Modifiers.NONE)).isFalse();
        assertThat(arranger.key(KeyCode.ESCAPE, Modifiers.NONE)).isFalse();
        assertThat(arranger.key(KeyCode.DELETE, Modifiers.NONE)).isFalse();
        designs.pickDesigns(List.of(first));
        assertThat(arranger.key(KeyCode.LEFT, SHORTCUT)).isFalse();
        assertThat(arranger.key(KeyCode.TAB, Modifiers.NONE)).isFalse();
        assertThat(arranger.key(KeyCode.N, SHORTCUT)).isFalse();
    }

    @Test
    void nGoesThroughTheDesignsAndBack() {
        designs.pickDesigns(List.of());
        arranger.key(KeyCode.N, Modifiers.NONE);
        assertThat(picked()).containsExactly(first);
        arranger.key(KeyCode.PAGE_DOWN, Modifiers.NONE);
        assertThat(picked()).containsExactly(second);
        arranger.key(KeyCode.N, Modifiers.NONE);
        assertThat(picked()).containsExactly(first);
        arranger.key(KeyCode.N, SHIFT);
        assertThat(picked()).containsExactly(second);
        arranger.key(KeyCode.PAGE_UP, Modifiers.NONE);
        assertThat(picked()).containsExactly(first);
    }

    @Test
    void deleteTakesOutAndEscapeLetsGo() {
        designs.pickDesigns(List.of(second));
        assertThat(arranger.key(KeyCode.BACK_SPACE, Modifiers.NONE)).isTrue();
        assertThat(ids(designs)).containsExactly(first);
        designs.pickDesigns(List.of(first));
        assertThat(arranger.key(KeyCode.ESCAPE, Modifiers.NONE)).isTrue();
        assertThat(picked()).isEmpty();
    }

    @Test
    void aScreenReaderHearsWhatIsPickedAndWhereInTheUnitOfTheApp() {
        Outlines outlines = new Outlines(designs, Runnable::run, Runnable::run);
        var placed = List.of(outlines.arrangement().of(second).orElseThrow());
        assertThat(Announcement.of(List.of("leaf.pes"), placed, arranger.field(), LengthUnit.MILLIMETERS))
                .isEqualTo("Hoop. leaf.pes picked, middle 40.0 mm right and 0.0 mm down of the hoop center, "
                        + "size 10.0 × 10.0 mm.");
        assertThat(Announcement.of(List.of("leaf.pes"), placed, arranger.field(), LengthUnit.INCHES))
                .contains("1.575 in right");
        assertThat(Announcement.of(List.of(), List.of(), arranger.field(), LengthUnit.INCHES))
                .isEqualTo("Hoop. No design is picked.");
    }

    @Test
    void anotherPickAfterThePressEndsItAndKeysDoNothingUntilTheButtonIsUp() {
        designs.pickDesigns(List.of(first));
        arranger.press(100, 50, VIEW, Button.PRIMARY, false);
        assertThat(arranger.key(KeyCode.N, Modifiers.NONE)).isTrue();
        assertThat(arranger.key(KeyCode.DELETE, Modifiers.NONE)).isTrue();
        assertThat(picked()).containsExactly(first);
        assertThat(ids(designs)).hasSize(2);
        designs.pickDesigns(List.of(second));
        arranger.drag(180, 90, VIEW, Modifiers.NONE);
        arranger.release(180, 90, VIEW, Modifiers.NONE);
        assertThat(transform(first)).isEqualTo(Transform.IDENTITY);
        assertThat(transform(second)).isEqualTo(new Transform(40_000, 0, 0, false, 1));
    }

    @Test
    void whateverHappensBetweenPressAndReleaseOnlyThePressedDesignsChange() {
        Random random = new Random(22);
        List<KeyCode> keys = List.of(KeyCode.N, KeyCode.PAGE_UP, KeyCode.DELETE, KeyCode.ESCAPE, KeyCode.LEFT);
        for (int round = 0; round < 500; round++) {
            designs.pickDesigns(List.of(random.nextBoolean() ? first : second));
            Set<ObjectId> pressed = picked();
            Map<ObjectId, Transform> before = Map.of(first, transform(first), second, transform(second));
            FrameBox box = arranger.frames(VIEW).getFirst().box();
            Point at = random.nextBoolean() ? box.middle()
                    : box.at(Handle.values()[random.nextInt(Handle.values().length)]);
            arranger.press(at.x() * 10, at.y() * 10, VIEW, Button.PRIMARY, false);
            for (int event = 0; event < 6; event++) {
                switch (random.nextInt(5)) {
                    case 0 -> {
                        // Once the press has ended, a key does what it always does.
                        if (arranger.holdsDesigns()) {
                            arranger.key(keys.get(random.nextInt(keys.size())), Modifiers.NONE);
                        }
                    }
                    case 1 -> designs.pickDesigns(List.of(random.nextBoolean() ? first : second));
                    case 2 -> designs.pickDesigns(List.of(first, second));
                    default -> arranger.drag(at.x() * 10 + random.nextInt(-80, 80),
                            at.y() * 10 + random.nextInt(-80, 80), VIEW, Modifiers.NONE);
                }
            }
            arranger.release(at.x() * 10 + 30, at.y() * 10 + 30, VIEW, Modifiers.NONE);

            assertThat(ids(designs)).containsExactly(first, second);
            for (ObjectId id : List.of(first, second)) {
                if (!pressed.contains(id)) {
                    assertThat(transform(id)).isEqualTo(before.get(id));
                }
            }
            designs.transform("Back", Map.of(first, Transform.IDENTITY, second,
                    new Transform(40_000, 0, 0, false, 1)));
        }
    }
}
