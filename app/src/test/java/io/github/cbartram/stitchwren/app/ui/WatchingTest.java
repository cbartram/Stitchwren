// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import javafx.scene.input.MouseEvent;
import javafx.scene.input.MouseButton;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel.Direction;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

// The theme is one for the whole program, and the sizes depend on it.
@Isolated
class WatchingTest {
    private static final List<String> NONE = List.of();

    private final List<TestWindow> started = new ArrayList<>();

    /** A started hoop holds threads and pictures until it lets go of them. */
    @AfterEach
    void release() throws Exception {
        for (TestWindow window : started) {
            window.run(() -> window.only(HoopArea.class).release());
        }
    }

    private static WatchViewModel watch(TestWindow window) {
        return window.only(HoopArea.class).watch();
    }

    private static List<String> words(TestWindow window) {
        return window.only(Timeline.class).lookupAll(".timeline-words > .label").stream()
                .map(node -> ((Label) node).getText())
                .toList();
    }

    private static void await(TestWindow window, BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + 20_000_000_000L;
        while (!FxToolkit.run(condition::getAsBoolean)) {
            assertThat(System.nanoTime()).isLessThan(end);
            window.layout();
            Thread.sleep(10);
        }
    }

    private static boolean sewnShown(TestWindow window) {
        SewnLayer layer = window.only(SewnLayer.class);
        return layer.isVisible() && layer.showsPicture();
    }

    private static void press(Node node, KeyCode key) {
        Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
    }

    @Test
    void theHoopSaysThatOnlyAPartIsShownAndGivesTheWayBack() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 12, NONE);
        WatchBanner banner = FxToolkit.run(() -> window.only(WatchBanner.class));
        assertThat(FxToolkit.run(banner::isVisible)).isFalse();
        // A window that was never shown lets go of the picture of its hoop.
        window.run(() -> window.only(HoopArea.class).start());
        started.add(window);

        window.run(() -> watch(window).moveTo(10));
        await(window, () -> watch(window).shown() == 10);

        assertThat(FxToolkit.run(banner::isVisible)).isTrue();
        assertThat(FxToolkit.run(() -> watch(window).shows())).startsWith("Shows 10 of ");
        assertThat(FxToolkit.run(() -> words(window))).containsExactly("3. Thread 3", "Stitch 10");

        window.run(() -> press(window.only(HoopArea.class), KeyCode.ESCAPE));
        await(window, () -> !banner.isVisible());

        assertThat(FxToolkit.run(() -> watch(window).watching())).isFalse();
        assertThat(FxToolkit.run(banner::isVisible)).isFalse();
        assertThat(FxToolkit.run(() -> sewnShown(window))).isFalse();

        window.run(() -> watch(window).moveTo(4));
        window.layout();
        window.run(() -> banner.lookupAll(".button").forEach(button -> ((Button) button).fire()));

        assertThat(FxToolkit.run(() -> watch(window).watching())).isFalse();
    }

    private TestWindow watched(int width, int height, int parts) throws Exception {
        TestWindow window = TestWindow.open(width, height, parts, NONE);
        window.run(() -> window.only(HoopArea.class).start());
        started.add(window);
        window.layout();
        return window;
    }

    private static Bounds inScene(Node node) {
        return node.localToScene(node.getBoundsInLocal());
    }

    @Test
    void inASmallWindowTheNoticeIsOneLineAndTheNextThreadStandsBesideTheTimeline() throws Exception {
        TestWindow window = watched(720, 480, 12);
        HoopArea hoop = FxToolkit.run(() -> window.only(HoopArea.class));
        WatchBanner banner = FxToolkit.run(() -> window.only(WatchBanner.class));
        HoopView view = FxToolkit.run(hoop::view);
        int change = FxToolkit.run(() -> watch(window).order().changes()[3]);

        window.run(() -> watch(window).moveTo(change));
        await(window, () -> watch(window).shown() == change);
        window.layout();

        FxToolkit.run(() -> {
            Bounds notice = inScene(banner);
            Button all = (Button) banner.lookup(".button");
            assertThat(notice.getMaxX()).isLessThanOrEqualTo(inScene(hoop).getMaxX());
            assertThat(notice.getHeight()).isLessThanOrEqualTo(all.getHeight() + 8);
            banner.getChildrenUnmodifiable().stream().filter(Node::isVisible).forEach(node ->
                    assertThat(inScene(node).getMaxX()).isLessThanOrEqualTo(notice.getMaxX()));
            assertThat(hoop.view()).isEqualTo(view);
            assertThat(words(window).getFirst()).startsWith("Next: Thread ");
            return null;
        });

        window.run(() -> watch(window).showAll());
        window.layout();

        assertThat(FxToolkit.run(hoop::view)).isEqualTo(view);
    }

    @Test
    void theWordsChangeTogetherWithThePicture() throws Exception {
        TestWindow window = watched(1440, 900, 12);
        CountDownLatch draw = new CountDownLatch(1);
        window.run(() -> window.only(SewnLayer.class).beforeDraw = () -> {
            try {
                draw.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        List<String> before = FxToolkit.run(() -> words(window));

        window.run(() -> watch(window).moveTo(10));
        window.layout();

        assertThat(FxToolkit.run(() -> window.only(WatchBanner.class).isVisible())).isFalse();
        assertThat(FxToolkit.run(() -> words(window))).isEqualTo(before);
        draw.countDown();
        await(window, () -> sewnShown(window));
        assertThat(FxToolkit.run(() -> window.only(WatchBanner.class).isVisible())).isTrue();
        assertThat(FxToolkit.run(() -> words(window))).contains("Stitch 10");
    }

    @Test
    void whenThePictureCannotBeDrawnTheWholeDesignComesBackAndTheHoopSaysSo() throws Exception {
        TestWindow window = watched(1440, 900, 12);
        window.run(() -> window.only(SewnLayer.class).beforeDraw = () -> {
            throw new StackOverflowError("for this test");
        });

        window.run(() -> watch(window).toggle(Direction.FORWARD));
        await(window, () -> !watch(window).watching());

        assertThat(FxToolkit.run(() -> watch(window).direction())).isEqualTo(Direction.STOPPED);
        assertThat(FxToolkit.run(() -> window.only(Label.class,
                label -> label.getStyleClass().contains("hoop-message")).getText()))
                .contains("Showing part way isn't possible");
    }

    @Test
    void newPicturesComeWhileTheViewIsZoomedAndTheDesignPlays() throws Exception {
        TestWindow window = watched(1440, 900, 12);
        HoopArea hoop = FxToolkit.run(() -> window.only(HoopArea.class));
        window.run(() -> watch(window).moveTo(1));
        await(window, () -> sewnShown(window));
        int before = FxToolkit.run(hoop::sewnPictures);

        for (int step = 2; step < 40; step++) {
            int at = step;
            window.run(() -> {
                watch(window).moveTo(at);
                HoopView view = hoop.view();
                // As a pinch or the wheel does it, with the zoom not over yet.
                hoop.paint(new HoopView(view.centerX(), view.centerY(), view.scale() * 1.01), true);
            });
            Thread.sleep(20);
        }

        assertThat(FxToolkit.run(hoop::sewnPictures)).isGreaterThan(before + 2);
    }

    @Test
    void theSpeedButtonHasANameAlsoWhenItShowsNone() throws Exception {
        TestWindow window = TestWindow.open(720, 480, 12, NONE);

        MenuButton speed = FxToolkit.run(() -> window.only(PlayControls.class).getChildren().stream()
                .filter(MenuButton.class::isInstance).map(MenuButton.class::cast).findFirst().orElseThrow());

        assertThat(FxToolkit.run(speed::getText)).isEmpty();
        assertThat(FxToolkit.run(speed::getAccessibleText)).isEqualTo("How fast it plays: Fast");
    }

    @Test
    void shortcutAndEnterPlaysAndNoOtherEntryHasThatKey() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 12, NONE);

        List<String> keys = FxToolkit.run(() -> window.only(MenuBar.class).getMenus().stream()
                .flatMap(menu -> menu.getItems().stream())
                .filter(item -> item.getAccelerator() != null
                        && item.getAccelerator().equals(KeyCombination.valueOf("Shortcut+Enter")))
                .map(MenuItem::getText)
                .toList());

        assertThat(keys).containsExactly("Play or pause sewing");
    }

    @Test
    void howeverManyJumpsAPartHasOnlyTheLastOnesAreMarked() throws Exception {
        TestWindow window = watched(1440, 900, 2);
        window.design(jumping(30_000), NONE);

        window.run(() -> watch(window).moveTo(29_000 * 2));
        await(window, () -> watch(window).shown() == 58_000);

        // A trim is two strokes of two points, a jump one, and each is drawn twice.
        assertThat(FxToolkit.run(() -> window.only(SewnLayer.class).marks()))
                .isEqualTo(SewnLayer.MARKED * (4 + 2) * 2);
    }

    /** Two stitches, a trim and a jump, again and again. */
    private static StitchPlan jumping(int times) {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < times; i++) {
            double x = -45 + i % 300 * 0.3;
            double y = -45 + i / 300 * 0.9;
            commands.add(new Command.Jump(new Point(x, y)));
            commands.add(new Command.Stitch(new Point(x, y)));
            commands.add(new Command.Stitch(new Point(x + 0.2, y + 0.5)));
            commands.add(new Command.Trim());
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x0A55A3, "Blue", "", ""), commands)));
    }

    @Test
    void escapeInAFieldTakesBackWhatWasTypedAndTheNextOneShowsTheWholeDesign() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 2, NONE);
        TextField search = FxToolkit.run(() -> window.only(TextField.class,
                field -> "Search by name".equals(field.getPromptText())));

        window.run(() -> {
            watch(window).moveTo(3);
            search.setText("rose");
            press(search, KeyCode.ESCAPE);
        });

        assertThat(FxToolkit.run(() -> watch(window).watching())).isTrue();
        assertThat(FxToolkit.run(() -> search.getText())).isEmpty();

        window.run(() -> press(search, KeyCode.ESCAPE));

        assertThat(FxToolkit.run(() -> watch(window).watching())).isFalse();
    }

    @Test
    void escapeOnTheTimelineGoesBackToo() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 12, NONE);

        window.run(() -> {
            watch(window).moveTo(4);
            window.designs.select(2);
            press(window.only(Timeline.Bar.class), KeyCode.ESCAPE);
        });

        assertThat(FxToolkit.run(() -> watch(window).watching())).isFalse();
        // The first Escape is about what is shown, and the picked part stays.
        assertThat(window.designs.selectedBlockProperty().get()).isEqualTo(2);
    }

    @Test
    void anotherThreadForAPartOrUndoShowsTheWholeDesignAndTheFilesHoldAllStitches() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 4, NONE);
        int all = FxToolkit.run(() -> window.designs.planProperty().get().stitchCount());

        window.run(() -> watch(window).moveTo(3));

        assertThat(FxToolkit.run(() -> window.designs.planProperty().get().stitchCount())).isEqualTo(all);

        window.run(() -> window.designs.recolorBlock(0, TestWindow.plan(4).blocks().get(1).thread()));

        assertThat(FxToolkit.run(() -> watch(window).position())).isEqualTo(all);

        window.run(() -> {
            watch(window).moveTo(3);
            window.designs.undo();
        });

        assertThat(FxToolkit.run(() -> watch(window).position())).isEqualTo(all);
    }

    @Test
    void playingStopsWhenTheWindowIsPutAway() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 12, NONE);

        window.run(() -> watch(window).toggle(Direction.FORWARD));
        window.run(() -> ((Stage) window.scene().getWindow()).setIconified(true));

        assertThat(FxToolkit.run(() -> watch(window).direction())).isEqualTo(Direction.STOPPED);
    }

    @Test
    void aClickOnAPartWhileWatchingGoesToItsStart() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 4, NONE);
        List<Integer> counts = FxToolkit.run(() -> window.designs.planProperty().get().blocks().stream()
                .map(StitchBlock::stitchCount)
                .toList());
        int before = counts.get(0) + counts.get(1);

        window.run(() -> watch(window).moveTo(1));
        window.run(() -> click(window.only(Timeline.Bar.class), 2.5 / 4));

        assertThat(FxToolkit.run(() -> watch(window).position())).isEqualTo(before);
        assertThat(window.designs.selectedBlockProperty().get()).isEqualTo(2);

        window.run(() -> {
            watch(window).toggle(WatchViewModel.Direction.FORWARD);
            click(window.only(Timeline.Bar.class), 1.5 / 4);
        });

        assertThat(FxToolkit.run(() -> watch(window).direction())).isEqualTo(WatchViewModel.Direction.FORWARD);
        assertThat(FxToolkit.run(() -> watch(window).position())).isBetween(counts.get(0), before - 1);
    }

    @Test
    void aClickOnAPartOfTheWholeDesignOnlyPicksIt() throws Exception {
        TestWindow window = TestWindow.open(1024, 700, 4, NONE);

        window.run(() -> click(window.only(Timeline.Bar.class), 2.5 / 4));

        assertThat(FxToolkit.run(() -> watch(window).watching())).isFalse();
        assertThat(window.designs.selectedBlockProperty().get()).isEqualTo(2);
    }

    private static void click(Timeline.Bar bar, double across) {
        // An event that is made up has its place in the scene.
        double x = bar.localToScene(bar.getWidth() * across, 0).getX();
        Event.fireEvent(bar, new MouseEvent(MouseEvent.MOUSE_PRESSED, x, 8, x, 8, MouseButton.PRIMARY, 1, false,
                false, false, false, true, false, false, false, false, true, null));
    }
}
