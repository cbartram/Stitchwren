// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.arrange.Arranger;
import io.github.cbartram.stitchwren.app.arrange.Outlines;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The hoop with two designs in it, laid out but never shown. */
class HoopAreaTest {
    private static final int WIDTH = 900;
    private static final int HEIGHT = 700;

    @TempDir
    private Path folder;

    private DesignViewModel designs;
    private HoopArea hoop;
    private final List<String> heard = new ArrayList<>();

    private static StitchPlan block(int rgb) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(-15, -10)));
        for (int row = 0; row <= 100; row++) {
            commands.add(new Command.Stitch(new Point(row % 2 == 0 ? -15 : 15, -10 + row * 0.2)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(rgb, "Thread", "", ""), commands)));
    }

    @BeforeEach
    void open() throws Exception {
        FxToolkit.start();
        Path first = Files.writeString(folder.resolve("first.pes"), "1");
        Path second = Files.writeString(folder.resolve("second.pes"), "2");
        FxToolkit.run(() -> {
            designs = new DesignViewModel(path -> new DecodedDesign(
                    block(path.endsWith("first.pes") ? 0x1B5E20 : 0x111111), "", List.of()),
                    Runnable::run, Runnable::run);
            designs.open(first);
            designs.add(List.of(second));
            designs.transform("Place", Map.of(ids().get(1), new Transform(45_000, 20_000, 0, false, 1)));
            designs.pickDesigns(List.of());
            hoop = new HoopArea(designs, new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)),
                    new SettingsStore(Optional.empty()), new SimpleBooleanProperty(false), new Outlines(designs));
            new Scene(hoop, WIDTH, HEIGHT);
            hoop.applyCss();
            hoop.layout();
            return null;
        });
        await(() -> hoop.outlines().arrangement().waiting().isEmpty());
    }

    @AfterEach
    void release() throws Exception {
        run(() -> hoop.release());
    }

    private List<ObjectId> ids() {
        return designs.documentProperty().get().objects().stream().map(DesignObject::id).toList();
    }

    private void await(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + 20_000_000_000L;
        while (!FxToolkit.run(condition::getAsBoolean)) {
            assertThat(System.nanoTime()).isLessThan(end);
            Thread.sleep(10);
        }
    }

    private void run(Runnable work) throws Exception {
        FxToolkit.run(() -> {
            work.run();
            return null;
        });
    }

    /** Where a position of the hoop is in the area. */
    private double[] at(double xMm, double yMm) {
        HoopView view = hoop.view();
        return new double[] {(xMm - view.centerX()) * view.scale() + WIDTH / 2.0,
                (yMm - view.centerY()) * view.scale() + HEIGHT / 2.0};
    }

    private void click(double xMm, double yMm) {
        double[] place = at(xMm, yMm);
        hoop.press(place[0], place[1], Arranger.Button.PRIMARY);
        hoop.release(place[0], place[1], Arranger.Modifiers.NONE);
    }

    private void startDrag(double xMm, double yMm, double toX, double toY) {
        double[] from = at(xMm, yMm);
        double[] to = at(toX, toY);
        hoop.press(from[0], from[1], Arranger.Button.PRIMARY);
        hoop.drag(to[0], to[1], Arranger.Modifiers.NONE);
    }

    private void type(KeyCode code, boolean shortcut) {
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        Event.fireEvent(hoop, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, shortcut && !mac, false,
                shortcut && mac));
    }

    private void releaseKey(KeyCode code) {
        Event.fireEvent(hoop, new KeyEvent(KeyEvent.KEY_RELEASED, "", "", code, false, false, false, false));
    }

    private Transform transform(int design) {
        return designs.documentProperty().get().objects().get(design).transform();
    }

    @Test
    void flatThreadsAreKeptInTheSettings() throws Exception {
        SettingsStore store = new SettingsStore(Optional.of(folder.resolve("settings")));
        boolean[] kept = FxToolkit.run(() -> {
            ((CheckMenuItem) hoop.viewItems().getLast()).setSelected(true);
            try {
                hoop.saveSettings(store);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            HoopArea next = new HoopArea(designs,
                    new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)), store, new SimpleBooleanProperty(false), new Outlines(designs));
            return new boolean[] {((CheckMenuItem) next.viewItems().getLast()).isSelected()};
        });

        assertThat(kept).containsExactly(true);
    }

    @Test
    void aDragOfADesignShowsTheWholeDesignAgain() throws Exception {
        run(() -> {
            click(0, 0);
            hoop.watch().moveTo(10);
            startDrag(0, 0, 0, 40);
        });

        await(() -> !hoop.watch().watching());
    }

    @Test
    void aDragThatEndsOutsideTheWindowWhilePlayingLeavesTheWholeDesign() throws Exception {
        run(() -> {
            click(0, 0);
            hoop.watch().moveTo(10);
            hoop.watch().toggle(WatchViewModel.Direction.FORWARD);
            startDrag(0, 0, 0, 40);
        });
        await(() -> !hoop.watch().watching());

        run(() -> hoop.release(-4000, -3000, Arranger.Modifiers.NONE));
        await(() -> hoop.settledProperty().get());

        assertThat(FxToolkit.run(() -> hoop.watch().direction())).isEqualTo(WatchViewModel.Direction.STOPPED);
        assertThat(FxToolkit.run(() -> hoop.watch().watching())).isFalse();
    }

    @Test
    void escapeWhileADesignIsPressedEndsThePressAndTheWatching() throws Exception {
        run(() -> click(0, 0));
        run(() -> {
            hoop.watch().moveTo(10);
            double[] from = at(0, 0);
            hoop.press(from[0], from[1], Arranger.Button.PRIMARY);
        });
        Transform before = FxToolkit.run(() -> transform(0));

        run(() -> {
            type(KeyCode.ESCAPE, false);
            double[] to = at(0, 40);
            hoop.drag(to[0], to[1], Arranger.Modifiers.NONE);
            hoop.release(to[0], to[1], Arranger.Modifiers.NONE);
        });

        assertThat(FxToolkit.run(() -> hoop.watch().watching())).isFalse();
        assertThat(FxToolkit.run(() -> transform(0))).isEqualTo(before);
    }

    @Test
    void movingTheViewKeepsWhatIsWatched() throws Exception {
        run(() -> {
            hoop.watch().moveTo(10);
            startDrag(40, -40, 30, -30);
        });
        Thread.sleep(100);

        assertThat(FxToolkit.run(() -> hoop.watch().position())).isEqualTo(10);
    }

    @Test
    void aDragShowsPicturesUntilTheTilesShowTheSame() throws Exception {
        run(() -> click(0, 0));
        assertThat(FxToolkit.run(() -> hoop.pickedFrames())).hasSize(1);
        run(() -> startDrag(0, 0, 0, 40));
        await(hoop::showsDragPictures);
        assertThat(FxToolkit.run(() -> transform(0))).isEqualTo(Transform.IDENTITY);
        assertThat(FxToolkit.run(() -> hoop.settledProperty().get())).isFalse();

        run(() -> {
            double[] to = at(0, 40);
            hoop.release(to[0], to[1], Arranger.Modifiers.NONE);
        });
        await(() -> hoop.settledProperty().get());

        assertThat(FxToolkit.run(() -> transform(0).y())).isBetween(39.0, 41.0);
        assertThat(FxToolkit.run(() -> hoop.drawnPlanProperty().get() == designs.planProperty().get())).isTrue();
    }

    @Test
    void theViewStaysWhileDesignsAreMovedAddedAndTakenOut() throws Exception {
        HoopView before = FxToolkit.run(() -> hoop.view());
        run(() -> {
            designs.transform("Far", Map.of(ids().get(0), new Transform(400_000, 0, 0, false, 1)));
            designs.copy(ids());
            designs.takeOut(List.of(ids().get(0)));
        });
        assertThat(FxToolkit.run(() -> hoop.view())).isEqualTo(before);
    }

    @Test
    void noCommandGetsAKeyDuringADragAndEscapeLeavesNoStep() throws Exception {
        run(() -> {
            hoop.getScene().getAccelerators().put(
                    javafx.scene.input.KeyCombination.valueOf("Shortcut+S"), () -> heard.add("save"));
            click(0, 0);
            startDrag(0, 0, 0, 40);
            type(KeyCode.S, true);
            type(KeyCode.DELETE, false);
            type(KeyCode.ESCAPE, false);
            double[] to = at(0, 40);
            hoop.release(to[0], to[1], Arranger.Modifiers.NONE);
        });
        assertThat(heard).isEmpty();
        assertThat(FxToolkit.run(() -> ids())).hasSize(2);
        assertThat(FxToolkit.run(() -> transform(0))).isEqualTo(Transform.IDENTITY);
        assertThat(FxToolkit.run(() -> designs.undoNameProperty().get())).isEqualTo("Place");
    }

    @Test
    void aKeyBetweenThePressAndTheFirstMovementLeavesTheDragWithWhatWasPressed() throws Exception {
        run(() -> {
            click(0, 0);
            double[] from = at(0, 0);
            double[] to = at(0, 30);
            hoop.press(from[0], from[1], Arranger.Button.PRIMARY);
            type(KeyCode.N, false);
            hoop.drag(to[0], to[1], Arranger.Modifiers.NONE);
            hoop.release(to[0], to[1], Arranger.Modifiers.NONE);
        });
        assertThat(FxToolkit.run(() -> designs.pickedDesignsProperty().get())).containsExactly(ids().get(0));
        assertThat(FxToolkit.run(() -> transform(0).y())).isBetween(29.0, 31.0);
        assertThat(FxToolkit.run(() -> transform(1).y())).isEqualTo(20);
    }

    @Test
    void anArrowKeyMovesThePickedDesignOnceItIsLetGo() throws Exception {
        run(() -> {
            click(0, 0);
            type(KeyCode.RIGHT, false);
            type(KeyCode.RIGHT, false);
        });
        assertThat(FxToolkit.run(() -> transform(0).x())).isZero();
        run(() -> releaseKey(KeyCode.RIGHT));
        assertThat(FxToolkit.run(() -> transform(0).x())).isEqualTo(2);
        assertThat(FxToolkit.run(() -> hoop.getAccessibleText())).contains("first.pes picked", "2.0 mm right");
    }
}
