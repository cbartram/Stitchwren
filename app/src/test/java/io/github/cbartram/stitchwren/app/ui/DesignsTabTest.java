// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.util.Map;
import io.github.cbartram.stitchwren.app.library.DesignFile;
import io.github.cbartram.stitchwren.app.library.ThumbnailCache;
import io.github.cbartram.stitchwren.app.library.ThumbnailLoader;
import io.github.cbartram.stitchwren.app.library.Thumbnailer;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated
class DesignsTabTest {
    private static TestWindow open(int width, int height, int designs) throws Exception {
        TestWindow window = TestWindow.open(width, height, 1, List.of());
        if (designs > 1) {
            window.add(TestWindow.plan(2), "leaf.pes", designs - 1);
        }
        return window;
    }

    private static DesignList list(TestWindow window) {
        return window.only(DesignList.class);
    }

    private static VBox tab(TestWindow window) {
        return window.only(VBox.class, box -> box.getStyleClass().contains("designs-tab"));
    }

    private static TextField field(TestWindow window, String name) {
        return window.only(TextField.class, field -> name.equals(field.getAccessibleText()));
    }

    private static void press(Node target, KeyCode key) {
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
    }

    private static boolean bothScroll(TestWindow window, ScrollPane pane) {
        boolean rows = list(window).lookupAll(".scroll-bar").stream()
                .anyMatch(node -> node instanceof ScrollBar bar && bar.getOrientation() == Orientation.VERTICAL
                        && bar.isVisible());
        return rows && pane.getContent().getLayoutBounds().getHeight()
                > pane.getViewportBounds().getHeight() + 0.5;
    }

    @Test
    void theTabOpensWhenADesignIsAddedAndNotWhenOneIsOpened() throws Exception {
        TestWindow window = open(1440, 900, 1);
        window.run(() -> assertThat(tab(window).isVisible()).isFalse());

        window.add(TestWindow.plan(2), "leaf.pes", 1);

        window.run(() -> {
            assertThat(tab(window).isVisible()).isTrue();
            assertThat(window.only(ToggleButton.class, tab -> "Designs".equals(tab.getText())).isSelected()).isTrue();
            assertThat(list(window).getItems()).hasSize(2);
            assertThat(list(window).getSelectionModel().getSelectedIndices()).containsExactly(1);
        });
    }

    @Test
    void theListAndTheHoopPickTheSame() throws Exception {
        TestWindow window = open(1440, 900, 3);
        window.run(() -> {
            var ids = list(window).getItems();
            window.designs.pickDesigns(List.of(ids.get(0), ids.get(2)));
            assertThat(list(window).getSelectionModel().getSelectedIndices()).containsExactly(0, 2);

            list(window).getSelectionModel().clearAndSelect(1);
            assertThat(window.designs.pickedDesignsProperty().get()).containsExactly(ids.get(1));
        });
    }

    @Test
    void enterTakesATypedValueAndEscapeBringsTheOldOneBack() throws Exception {
        TestWindow window = open(1440, 900, 2);
        window.run(() -> {
            TextField across = field(window, "Across");
            String before = across.getText();

            across.setText("7,5");
            press(across, KeyCode.ESCAPE);
            assertThat(across.getText()).isEqualTo(before);
            across.setText("abc");
            press(across, KeyCode.ENTER);
            assertThat(across.getText()).isEqualTo(before);
            assertThat(window.designs.undoNameProperty().get()).isEqualTo("Add design");

            across.setText("7,5");
            press(across, KeyCode.ENTER);
            assertThat(across.getText()).isEqualTo("7.5 mm");
            assertThat(window.designs.undoNameProperty().get()).isEqualTo("Move design");
            // Or undo in the field would bring back old text instead of undoing the step.
            assertThat(across.isUndoable()).isFalse();
            Event.fireEvent(across, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, false,
                    !System.getProperty("os.name").startsWith("Mac"), false,
                    System.getProperty("os.name").startsWith("Mac")));
            assertThat(window.designs.undoNameProperty().get()).isEqualTo("Add design");
            assertThat(across.getText()).isEqualTo(before);
        });
    }

    @Test
    void aCardOfTheLibraryAddsOnlyByItsOwnKey(@TempDir Path folder) throws Exception {
        FxToolkit.start();
        DesignFile rose = new DesignFile(Files.writeString(folder.resolve("rose.pes"), "x"), 1, 1);
        List<Path> opened = new ArrayList<>();
        List<Path> added = new ArrayList<>();
        SimpleBooleanProperty possible = new SimpleBooleanProperty(false);
        FxToolkit.run(() -> {
            ThumbnailLoader thumbnails = new ThumbnailLoader(new Thumbnailer(DesignFiles::read),
                    new ThumbnailCache(folder.resolve("cache"), ThumbnailCache.MAX_BYTES), _ -> { }, _ -> { }, 1);
            DesignGrid grid = new DesignGrid(thumbnails, opened::add);
            grid.onAdd(added::add, possible);
            grid.show(List.of(rose));
            // The first design is picked when the list gets the focus.
            press(grid, KeyCode.RIGHT);
            KeyEvent shiftEnter = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, true, false, false,
                    false);
            Event.fireEvent(grid, shiftEnter);
            assertThat(opened).isEmpty();
            assertThat(added).isEmpty();

            possible.set(true);
            Event.fireEvent(grid, shiftEnter);
            assertThat(added).containsExactly(rose.file());
            assertThat(opened).isEmpty();
            press(grid, KeyCode.ENTER);
            assertThat(opened).containsExactly(rose.file());
            return null;
        });
    }

    @Test
    void whatActsOnTheLayoutTakesATypedNumberFirst() throws Exception {
        TestWindow window = open(1440, 900, 2);
        window.run(() -> {
            boolean mac = System.getProperty("os.name").startsWith("Mac");
            TextField across = field(window, "Across");
            MenuBar menus = window.only(MenuBar.class);
            MenuItem center = menus.getMenus().get(1).getItems().stream()
                    .filter(item -> "Center in the hoop".equals(item.getText())).findFirst().orElseThrow();

            // The keys of a menu, such as the one that saves. No entry has these, so no dialog of the system opens.
            across.requestFocus();
            across.setText("20");
            Event.fireEvent(across, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.J, false, !mac, false, mac));
            assertThat(window.designs.undoNameProperty().get()).isEqualTo("Move design");
            assertThat(across.getText()).isEqualTo("20.0 mm");

            // An entry of a menu acts after the number is taken.
            across.setText("30");
            center.fire();
            assertThat(window.designs.undoNameProperty().get()).isEqualTo("Center design");
            window.designs.undo();
            assertThat(across.getText()).isEqualTo("30.0 mm");

            // A text that is no number is put back, and the entry still does its work.
            across.setText("abc");
            center.fire();
            assertThat(across.getText()).isEqualTo("0.0 mm");

            // A button that takes no focus.
            across.setText("25");
            Button remove = (Button) list(window).lookupAll(".remove").iterator().next();
            remove.fire();
            assertThat(list(window).getItems()).hasSize(1);
            window.designs.undo();
            assertThat(window.designs.undoNameProperty().get()).isEqualTo("Move design");
        });
    }

    private static ActionButton button(TestWindow window, String words) {
        return window.only(ActionButton.class,
                button -> String.valueOf(button.button().getAccessibleText()).startsWith(words));
    }

    private static Bounds inScene(Node node) {
        return node.localToScene(node.getBoundsInLocal());
    }

    private static void mouse(Node target, javafx.event.EventType<MouseEvent> type, Point2D at) {
        Point2D local = target.sceneToLocal(at);
        Event.fireEvent(target, new MouseEvent(type, local.getX(), local.getY(), at.getX(), at.getY(),
                MouseButton.PRIMARY, 1, false, false, false, false, type == MouseEvent.MOUSE_PRESSED, false, false,
                true, false, true, null));
    }

    @Test
    void aClickAfterTypingLandsWhereItWasAimed() throws Exception {
        for (int[] size : new int[][] {{1440, 900}, {1024, 700}, {720, 480}}) {
            TestWindow window = open(size[0], size[1], 2);
            window.run(() -> window.designs.pickDesigns(List.of(list(window).getItems().getFirst())));
            window.layout();
            Button turn = button(window, "Turn").button();
            ScrollPane pane = window.only(ScrollPane.class,
                    found -> found.getParent().getStyleClass().contains("designs-tab"));
            window.run(() -> ScrollAreas.reveal(pane, turn));
            window.layout();
            Point2D[] aim = new Point2D[1];
            window.run(() -> {
                Bounds at = inScene(turn);
                aim[0] = new Point2D(at.getCenterX(), at.getCenterY());
                TextField width = field(window, "Width");
                width.requestFocus();
                // About 70 %, which brings the longest warning.
                width.setText("10 mm");
                mouse(turn, MouseEvent.MOUSE_PRESSED, aim[0]);
                // What leaving the field does. A window that is never shown doesn't tell a field that it lost
                // the focus.
                ((Runnable) width.getProperties().get(NumberField.class)).run();
            });
            window.layout();
            window.run(() -> {
                assertThat(window.designs.undoNameProperty().get()).as("%s", size[0]).isEqualTo("Resize design");
                assertThat(inScene(turn).contains(aim[0])).as("%s: %s %s", size[0], inScene(turn), aim[0]).isTrue();
                mouse(turn, MouseEvent.MOUSE_RELEASED, aim[0]);
                assertThat(window.designs.undoNameProperty().get()).isEqualTo("Turn design");
            });
        }
    }

    @Test
    void aButtonThatIsOffKeepsItsPlaceInTheKeyboardOrderAndDoesNothing() throws Exception {
        TestWindow window = open(1440, 900, 2);
        window.run(() -> {
            ActionButton space = button(window, "Space out from left");
            var before = window.designs.documentProperty().get();

            assertThat(space.button().isDisabled()).isFalse();
            assertThat(space.button().isFocusTraversable()).isTrue();
            assertThat(space.button().getAccessibleText()).contains("off. Pick at least three designs.");
            space.button().fire();
            assertThat(window.designs.documentProperty().get()).isEqualTo(before);
        });
    }

    private static StitchPlan dot(int color) {
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(color, "Color", "", ""), List.of(
                new Command.Jump(new Point(0, 0)), new Command.Stitch(new Point(3, 0)),
                new Command.Stitch(new Point(3, 3))))));
    }

    private static boolean scrolls(Node area) {
        return area.lookupAll(".scroll-bar").stream().anyMatch(node -> node instanceof ScrollBar bar
                && bar.getOrientation() == Orientation.VERTICAL && bar.isVisible() && bar.getParent() == area
                || node instanceof ScrollBar flow && flow.getOrientation() == Orientation.VERTICAL && flow.isVisible()
                        && flow.getParent().getParent() == area);
    }

    @Test
    void oneAreaScrollsAndReachesEverythingWithANoticeAndEveryLine() throws Exception {
        for (int[] size : new int[][] {{1440, 900}, {1024, 700}, {720, 480}}) {
            TestWindow window = TestWindow.empty(size[0], size[1], java.util.Optional.empty(), Runnable::run);
            window.design(dot(0x102030), List.of("Something in the file was guessed."));
            window.add(dot(0x405060), "second.pes", 1);
            window.add(dot(0x102030), "third.pes", 1);
            window.run(() -> {
                var ids = window.designs.documentProperty().get().objects();
                window.designs.transform("Apart", java.util.Map.of(
                        ids.get(0).id(), new Transform(-30_000, 0, 0, false, 1),
                        ids.get(2).id(), new Transform(30_000, 0, 0, false, 1)));
                window.designs.setFewerThreadChanges(true);
                window.designs.pickDesigns(List.of(ids.get(0).id()));
            });
            window.layout();
            ScrollPane pane = window.only(ScrollPane.class,
                    found -> found.getParent().getStyleClass().contains("designs-tab"));
            Label order = window.only(Label.class, label -> label.getStyleClass().contains("order-note")
                    && label.isVisible() && !label.getText().isEmpty());
            for (Node wanted : List.of(button(window, "Turn").button(), button(window, "Space out from top").button(),
                    order)) {
                window.run(() -> ScrollAreas.reveal(pane, wanted));
                window.layout();
                window.run(() -> {
                    String where = size[0] + " " + wanted;
                    assertThat(inScene(wanted).getMaxY()).as(where).isLessThanOrEqualTo(inScene(pane).getMaxY() + 1);
                    assertThat(inScene(wanted).getMinY()).as(where).isGreaterThanOrEqualTo(inScene(pane).getMinY() - 1);
                    assertThat(scrolls(pane) && scrolls(list(window))).as("two areas at %s", size[0]).isFalse();
                });
            }
            window.run(() -> assertThat(inScene(pane).getMaxY()).isLessThanOrEqualTo(
                    inScene(window.only(Timeline.class)).getMinY() + 1));
        }
    }

    @Test
    void altWithUpChangesTheOrderAndDeleteTakesOut() throws Exception {
        TestWindow window = open(1440, 900, 3);
        window.run(() -> {
            var list = list(window);
            var last = list.getItems().get(2);
            list.getSelectionModel().clearAndSelect(2);

            Event.fireEvent(list, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.UP, false, false, true, false));
            assertThat(list.getItems().indexOf(last)).isEqualTo(1);
            assertThat(window.designs.pickedDesignsProperty().get()).containsExactly(last);

            press(list, KeyCode.DELETE);
            assertThat(list.getItems()).hasSize(2).doesNotContain(last);
        });
    }

    @Test
    void everythingIsReachedAtEverySizeWithOneTwoAndThirtyDesigns() throws Exception {
        for (int[] size : new int[][] {{1440, 900}, {1024, 700}, {720, 480}}) {
            for (int count : new int[] {1, 2, 30}) {
                TestWindow window = open(size[0], size[1], count);
                if (count == 1) {
                    window.add(TestWindow.plan(2), "leaf.pes", 1);
                    window.run(() -> window.designs.takeOut(List.of(list(window).getItems().get(1))));
                }
                window.run(() -> window.designs.pickDesigns(List.of(list(window).getItems().getFirst())));
                window.layout();
                String where = size[0] + " with " + count;
                Button last = window.only(Button.class,
                        button -> String.valueOf(button.getAccessibleText()).startsWith("Space out from top"));
                ScrollPane below = window.only(ScrollPane.class,
                        pane -> pane.getParent().getStyleClass().contains("designs-tab"));
                window.run(() -> assertThat(bothScroll(window, below)).as(where).isFalse());
                window.run(() -> ScrollAreas.reveal(below, last));
                window.layout();
                window.run(() -> {
                    assertThat(bothScroll(window, below)).as(where).isFalse();
                    assertThat(list(window).getHeight()).as(where)
                            .isGreaterThanOrEqualTo(Math.min(2, count) * DesignList.ROW);
                    Bounds shown = below.localToScene(below.getBoundsInLocal());
                    Bounds button = last.localToScene(last.getBoundsInLocal());
                    assertThat(button.getMaxY()).as(where).isLessThanOrEqualTo(shown.getMaxY() + 1);
                    assertThat(button.getMaxX()).as(where).isLessThanOrEqualTo(shown.getMaxX() + 1);
                    assertThat(shown.getMaxY()).as(where)
                            .isLessThanOrEqualTo(window.only(Timeline.class)
                                    .localToScene(window.only(Timeline.class).getBoundsInLocal()).getMinY() + 1);
                });
            }
        }
    }

    @Test
    void theStitchesOfALayoutThatIsGoneAreLetGo() throws Exception {
        TestWindow window = TestWindow.empty(1024, 700, Optional.empty(), Runnable::run);
        List<WeakReference<StitchPlan>> read = new ArrayList<>();
        window.run(() -> window.designs.askBeforeDiscarding(_ -> true));
        for (int round = 0; round < 8; round++) {
            StitchPlan opened = TestWindow.plan(2);
            StitchPlan added = TestWindow.plan(3);
            read.add(new WeakReference<>(opened));
            read.add(new WeakReference<>(added));
            window.design(opened, List.of());
            window.add(added, "leaf.pes", 1);
        }
        // The pictures of the list are drawn in the background, and hold their design until then.
        long alive = read.size();
        for (int tries = 0; tries < 200 && alive > 4; tries++) {
            System.gc();
            Thread.sleep(20);
            window.layout();
            alive = read.stream().filter(one -> one.get() != null).count();
        }
        // The layout that is open, and at most the one before it, which the view model notes as given up.
        assertThat(alive).isLessThanOrEqualTo(4);
    }

    @ParameterizedTest
    @CsvSource({"720, 480", "1440, 900"})
    void theLineAboutDesignsOnEachOtherKeepsItsRoomWithAnyName(int width, int height) throws Exception {
        String wide = "W".repeat(40) + " " + "M".repeat(30) + ".pes";
        TestWindow window = TestWindow.open(width, height, 1, List.of());
        window.add(TestWindow.plan(2), wide, 1);
        Label line = window.only(Label.class,
                label -> String.valueOf(label.getText()).startsWith("There was no free room") && label.isVisible());
        double with = title(window, wide);

        assertThat(line.getTooltip().getText()).contains(wide);
        assertThat(line.getAccessibleText()).contains(wide);
        assertThat(line.getText()).doesNotContain(wide).contains("…");

        var first = window.designs.documentProperty().get().objects().getFirst();
        window.run(() -> window.designs.transform("Move design",
                Map.of(first.id(), first.transform().movedTo(60, 0))));

        assertThat(title(window, wide)).isEqualTo(with);
        assertThat(line.getText()).isEmpty();
    }

    /** How far down the name above the numbers is. */
    private static double title(TestWindow window, String name) throws Exception {
        window.layout();
        Label title = window.only(Label.class, label -> label.getStyleClass().contains("part-title")
                && name.equals(label.getText()));
        return FxToolkit.run(() -> title.localToScene(0, 0).getY());
    }
}
