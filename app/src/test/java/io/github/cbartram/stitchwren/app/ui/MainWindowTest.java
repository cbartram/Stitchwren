// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.hoop.WheelSettings;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.nio.file.Path;
import java.util.Optional;
import java.util.List;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.api.io.TempDir;

// The theme is one for the whole program, and the sizes depend on it.
@Isolated
class MainWindowTest {
    private static final List<String> NONE = List.of();
    private static final List<String> WARNING = List.of("Something was guessed.");

    private static boolean scrolls(Node node) {
        return node instanceof ScrollPane || node instanceof ListView<?>;
    }

    private static boolean shown(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (!at.isVisible()) {
                return false;
            }
        }
        return true;
    }

    private static boolean inside(Node node, Class<?> type) {
        for (Node at = node.getParent(); at != null; at = at.getParent()) {
            if (type.isInstance(at)) {
                return true;
            }
        }
        return false;
    }

    private static ToggleButton tab(TestWindow window, String title) {
        return window.only(ToggleButton.class, button -> button.getText().equals(title));
    }

    private static ThreadList parts(TestWindow window) {
        return window.only(ThreadList.class);
    }

    /** The scroll pane below the list of parts, and the one of the tab "Check". */
    private static ScrollPane pane(TestWindow window, Class<? extends SideTab> holding) {
        return window.only(ScrollPane.class, pane -> {
            boolean check = "Check".equals(pane.getAccessibleText());
            boolean below = pane.getStyleClass().contains("when-short")
                    && pane.getParent().getStyleClass().contains("threads-tab");
            return holding == CheckTab.class ? check : below;
        });
    }

    private static boolean overflows(ScrollPane pane) {
        return pane.getContent().getLayoutBounds().getHeight() > pane.getViewportBounds().getHeight() + 0.5;
    }

    private static boolean hasScrollBar(Node area, Orientation orientation) {
        return area.lookupAll(".scroll-bar").stream()
                .anyMatch(node -> node instanceof ScrollBar bar && bar.getOrientation() == orientation
                        && bar.isVisible());
    }

    @Test
    void noAreaThatScrollsLiesInsideOfAnother() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 12, WARNING);

        List<Node> areas = FxToolkit.run(() -> window.nodes().stream().filter(MainWindowTest::scrolls).toList());

        // The designs of the library, the parts, what is below them, the check and the warnings.
        assertThat(areas).hasSizeGreaterThanOrEqualTo(5);
        assertThat(FxToolkit.run(() -> areas.stream()
                // The list of designs shows all its rows where it lies inside of one that scrolls, see ListAndRest.
                // DesignsTabTest checks that only one of the two scrolls.
                .filter(area -> !(area instanceof DesignList))
                .filter(area -> inside(area, ScrollPane.class) || inside(area, ListView.class))
                .toList())).isEmpty();
    }

    @Test
    void twelvePartsAreSeenWithoutScrolling() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 12, NONE);

        boolean[] scrolling = FxToolkit.run(() -> new boolean[] {
                hasScrollBar(parts(window), Orientation.VERTICAL),
                hasScrollBar(parts(window), Orientation.HORIZONTAL),
                overflows(pane(window, ThreadsTab.class))});
        window.run(() -> tab(window, "Check").fire());
        window.layout();

        assertThat(scrolling).containsOnly(false);
        assertThat(FxToolkit.run(() -> hasScrollBar(pane(window, CheckTab.class), Orientation.HORIZONTAL))).isFalse();
    }

    @Test
    void threeHundredPartsFitTheTimeline() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 300, NONE);

        Timeline.Bar bar = FxToolkit.run(() -> window.only(Timeline.Bar.class));

        assertThat(bar.lies().parts()).isEqualTo(300);
        assertThat(bar.lies().end(299)).isEqualTo(bar.getWidth());
        assertThat(bar.localToScene(bar.getBoundsInLocal()).getMaxX()).isLessThan(window.scene().getWidth());
        assertThat(FxToolkit.run(() -> hasScrollBar(parts(window), Orientation.HORIZONTAL))).isFalse();
    }

    @Test
    void everythingIsReachedWithTheKeyboardAtTheSmallerSizes() throws Exception {
        for (int[] size : new int[][] {{1024, 700}, {720, 480}}) {
            TestWindow window = TestWindow.open(size[0], size[1], 12, WARNING);
            for (String title : List.of("Threads", "Check")) {
                window.run(() -> {
                    tab(window, title).fire();
                    window.designs.select(3);
                });
                window.layout();
                List<Node> controls = FxToolkit.run(() -> window.nodes().stream()
                        .filter(node -> node instanceof ButtonBase || node instanceof CheckBox
                                || node instanceof TextField || node instanceof ChoiceBox<?>
                                || node instanceof ListView<?> && shown(node) || node instanceof Timeline.Bar
                                || node instanceof HoopArea)
                        .filter(node -> shown(node) && !node.isDisabled())
                        .filter(node -> !inside(node, MenuBar.class) && !inside(node, ScrollBar.class))
                        .toList());
                assertThat(controls).hasSizeGreaterThan(6);
                for (Node control : controls) {
                    // A tab that isn't open is reached with the arrow keys from the open one.
                    if (control instanceof ToggleButton button && !button.isSelected()) {
                        continue;
                    }
                    assertThat(control.isFocusTraversable()).as("%s", control).isTrue();
                    window.run(control::requestFocus);
                    window.layout();
                    Bounds bounds = FxToolkit.run(() -> control.localToScene(control.getBoundsInLocal()));
                    String where = size[0] + " " + title + " " + control;
                    assertThat(bounds.getMinX()).as(where).isGreaterThanOrEqualTo(-4);
                    assertThat(bounds.getMaxX()).as(where).isLessThanOrEqualTo(window.scene().getWidth() + 4);
                    assertThat(bounds.getMinY()).as(where).isGreaterThanOrEqualTo(-4);
                    // Lists and the hoop may be cut at their lower end, so their upper part is what counts.
                    double needed = control instanceof ListView<?> || control instanceof HoopArea
                            ? bounds.getMinY() + 40 : bounds.getMaxY();
                    assertThat(needed).as(where).isLessThanOrEqualTo(window.scene().getHeight() + 4);
                }
            }
        }
    }

    @Test
    void theArrowKeysOpenAnotherTab() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 2, NONE);

        window.run(() -> Event.fireEvent(tab(window, "Threads"), key(KeyCode.RIGHT)));

        assertThat(FxToolkit.run(() -> tab(window, "Check").isSelected())).isTrue();
        assertThat(FxToolkit.run(() -> tab(window, "Check").isFocusTraversable())).isTrue();
        assertThat(FxToolkit.run(() -> tab(window, "Threads").isFocusTraversable())).isFalse();
    }

    @Test
    void theAllThreadsMenuHoldsWhatConcernsAllThreads() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 2, NONE);

        List<String> items = FxToolkit.run(() -> window
                .only(MenuButton.class, button -> button.getText().equals("All threads"))
                .getItems().stream().map(MenuItem::getText).toList());

        assertThat(items).contains("Match all to Brother (64 colors)…", "Import my threads…", "Reset threads");
    }

    @Test
    void theTimelineTheListAndTheKeysPickTheSamePart() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 12, NONE);
        Timeline.Bar bar = FxToolkit.run(() -> window.only(Timeline.Bar.class));

        window.run(() -> {
            double x = bar.localToScene((bar.lies().start(4) + bar.lies().end(4)) / 2, 10).getX();
            Event.fireEvent(bar, new MouseEvent(MouseEvent.MOUSE_PRESSED, x, 10, x, 10, MouseButton.PRIMARY, 1,
                    false, false, false, false, true, false, false, true, false, false, new PickResult(bar, x, 10)));
        });
        int clicked = FxToolkit.run(() -> parts(window).getSelectionModel().getSelectedIndex());
        window.run(() -> Event.fireEvent(bar, key(KeyCode.RIGHT)));

        assertThat(clicked).isEqualTo(4);
        assertThat(window.designs.selectedBlockProperty().get()).isEqualTo(5);
        assertThat(FxToolkit.run(() -> parts(window).getSelectionModel().getSelectedIndex())).isEqualTo(5);
        assertThat(FxToolkit.run(() -> (String) bar.queryAccessibleAttribute(
                javafx.scene.AccessibleAttribute.VALUE_STRING))).startsWith("Part 6, Thread 6, ");
    }

    @Test
    void aDesignWithAProblemOpensTheCheckAndItsTabSaysSo() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 2, WARNING);

        assertThat(FxToolkit.run(() -> tab(window, "Check").isSelected())).isTrue();
        assertThat(FxToolkit.run(() -> tab(window, "Check").getAccessibleText())).isEqualTo("Check, 1 warning");
        assertThat(FxToolkit.run(() -> tab(window, "Check").getGraphic())).isNotNull();

        window.run(() -> {
            tab(window, "Threads").fire();
            window.designs.select(0);
            window.designs.recolorBlock(0, TestWindow.plan(2).blocks().get(1).thread());
        });
        window.layout();

        // It stays where the person went, and the sign stays in sight.
        assertThat(FxToolkit.run(() -> tab(window, "Threads").isSelected())).isTrue();
        assertThat(FxToolkit.run(() -> tab(window, "Check").getAccessibleText())).isEqualTo("Check, 1 warning");
    }

    @Test
    void aDesignWithoutAProblemStaysOnTheThreads() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 2, NONE);

        assertThat(FxToolkit.run(() -> tab(window, "Threads").isSelected())).isTrue();
        assertThat(FxToolkit.run(() -> tab(window, "Check").getAccessibleText()))
                .isEqualTo("Check, no problems found");
    }

    @Test
    void theWheelAtTheEndOfTheListMovesNothingElse() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 60, NONE);
        VirtualFlow<?> flow = FxToolkit.run(() -> (VirtualFlow<?>) parts(window).lookup(".virtual-flow"));
        window.run(() -> flow.setPosition(1));
        window.layout();
        HoopArea hoop = FxToolkit.run(() -> window.only(HoopArea.class));
        window.run(hoop::start);
        HoopView before = FxToolkit.run(hoop::view);
        double[] positions = FxToolkit.run(() -> positions(window, flow));

        window.run(() -> Event.fireEvent(flow, scroll(-200, false)));
        window.layout();

        assertThat(FxToolkit.run(hoop::view)).isEqualTo(before);
        assertThat(positions[0]).isEqualTo(1);
        assertThat(FxToolkit.run(() -> positions(window, flow))).containsExactly(positions);
    }

    private static double[] positions(TestWindow window, VirtualFlow<?> flow) {
        return new double[] {flow.getPosition(), pane(window, ThreadsTab.class).getVvalue(),
                pane(window, CheckTab.class).getVvalue()};
    }

    @Test
    void theWheelOverTheHoopMovesOrWithCtrlZooms() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 2, NONE);
        HoopArea hoop = FxToolkit.run(() -> window.only(HoopArea.class));
        window.run(hoop::start);
        HoopView start = FxToolkit.run(hoop::view);

        window.run(() -> Event.fireEvent(hoop, scroll(-40, false)));
        HoopView moved = FxToolkit.run(hoop::view);
        window.run(() -> Event.fireEvent(hoop, scroll(40, true)));
        HoopView zoomed = FxToolkit.run(hoop::view);

        assertThat(moved.scale()).isEqualTo(start.scale());
        assertThat(moved.centerY()).isGreaterThan(start.centerY());
        assertThat(zoomed.scale()).isGreaterThan(moved.scale());
    }

    @Test
    void thePickedPartIsNamedBesideTheTimelineWhichStaysAsItIs() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 12, NONE);
        Timeline.Bar bar = FxToolkit.run(() -> window.only(Timeline.Bar.class));
        List<String> all = words(window);
        // Read and picked in one go, so that nothing else happens in between.
        double[] widths = FxToolkit.run(() -> {
            double before = bar.getWidth();
            window.designs.select(3);
            window.scene().getRoot().applyCss();
            window.scene().getRoot().layout();
            return new double[] {before, bar.getWidth()};
        });

        assertThat(all).containsExactly("", "114 stitches");
        assertThat(words(window)).containsExactly("4. Thread 4", "7 stitches");
        assertThat(widths[1]).isEqualTo(widths[0]);
    }

    private static List<String> words(TestWindow window) throws Exception {
        return FxToolkit.run(() -> window.only(Timeline.class).lookupAll(".timeline-words > .label").stream()
                .map(node -> ((javafx.scene.control.Label) node).getText())
                .toList());
    }

    @Test
    void aThousandPartsShowTheirColorsAndAreNotCoveredByDividers() throws Exception {
        TestWindow window = TestWindow.open(878, 700, 1000, NONE);

        FxToolkit.run(() -> {
            Timeline.Bar bar = window.only(Timeline.Bar.class);
            List<Rectangle> segments = rectangles(bar, "timeline-segment");
            int shown = 0;
            for (int i = 0; i < segments.size(); i++) {
                Rectangle segment = segments.get(i);
                if (segment.getWidth() > 0) {
                    shown++;
                    assertThat(bar.lies().partAt(segment.getX() + segment.getWidth() / 2)).isEqualTo(i);
                }
            }
            assertThat(shown).isGreaterThan(500);
            assertThat(rectangles(bar, "timeline-divider")).allMatch(line -> line.getWidth() == 0);
            return null;
        });
    }

    @Test
    void neighborsOfOneThreadAreDividedWhereThereIsRoom() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 0, NONE);
        window.design(TestWindow.plan(200, 1), NONE);

        List<Rectangle> lines = FxToolkit.run(() ->
                rectangles(window.only(Timeline.Bar.class), "timeline-divider"));

        assertThat(lines.subList(1, lines.size())).allMatch(line -> line.getWidth() == 1);
    }

    private static List<Rectangle> rectangles(Timeline.Bar bar, String kind) {
        return bar.getChildrenUnmodifiable().stream()
                .filter(node -> node.getStyleClass().contains(kind))
                .map(Rectangle.class::cast)
                .toList();
    }

    @Test
    void theWheelThatZoomsStillMovesTheDesignSideways(@TempDir Path settings) throws Exception {
        new WheelSettings(WheelSettings.Use.ZOOM, WheelSettings.Speed.NORMAL)
                .save(new SettingsStore(Optional.of(settings)));
        TestWindow window = TestWindow.empty(1024, 700, Optional.of(settings), Runnable::run);
        window.design(TestWindow.plan(2), NONE);
        HoopArea hoop = FxToolkit.run(() -> window.only(HoopArea.class));
        window.run(hoop::start);
        HoopView start = FxToolkit.run(hoop::view);

        window.run(() -> Event.fireEvent(hoop, scroll(-40, 0, false)));
        HoopView sideways = FxToolkit.run(hoop::view);
        window.run(() -> Event.fireEvent(hoop, scroll(0, 40, false)));
        HoopView zoomed = FxToolkit.run(hoop::view);

        assertThat(sideways.scale()).isEqualTo(start.scale());
        assertThat(sideways.centerX()).isGreaterThan(start.centerX());
        assertThat(zoomed.scale()).isGreaterThan(sideways.scale());
    }

    private static KeyEvent key(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
    }

    /** One step of a mouse wheel, with Ctrl or Command when asked for. */
    private static ScrollEvent scroll(double deltaY, boolean shortcut) {
        return scroll(0, deltaY, shortcut);
    }

    private static ScrollEvent scroll(double deltaX, double deltaY, boolean shortcut) {
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        return new ScrollEvent(ScrollEvent.SCROLL, 100, 100, 100, 100, false, shortcut && !mac, false,
                shortcut && mac, false, false, deltaX, deltaY, deltaX, deltaY,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null);
    }
}
