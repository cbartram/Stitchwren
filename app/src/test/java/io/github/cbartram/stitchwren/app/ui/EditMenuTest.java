// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.arrange.Outlines;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EditMenuTest {
    private static final boolean MAC = System.getProperty("os.name").startsWith("Mac");

    @TempDir
    Path folder;

    @BeforeAll
    static void start() {
        FxToolkit.start();
    }

    @Test
    void namesTheStepsAndLeavesTheShortcutsToATextField() throws Exception {
        Path file = Files.write(folder.resolve("rose.pes"), new byte[] {1});
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(PecPalette.threads().get(1),
                List.of(new Command.Jump(new Point(0, 0)), new Command.Stitch(new Point(0, 2))))));
        FxToolkit.run(() -> {
            DesignViewModel designs = new DesignViewModel(_ -> new DecodedDesign(plan, "", List.of()),
                    Runnable::run, Runnable::run);
            Stage stage = new Stage();
            Menu edit = EditMenu.create(stage, designs, arranging(designs));
            TextField text = new TextField();
            VBox root = new VBox(new MenuBar(edit), text);
            stage.setScene(new Scene(root));
            root.applyCss();
            MenuItem undo = edit.getItems().getFirst();
            MenuItem redo = edit.getItems().get(1);
            designs.open(file);
            assertThat(undo.getText()).isEqualTo("Undo");
            assertThat(undo.isDisable()).isTrue();

            designs.recolorBlock(0, PecPalette.threads().get(20));
            assertThat(undo.getText()).isEqualTo("Undo Change thread");
            assertThat(undo.isDisable()).isFalse();
            assertThat(redo.isDisable()).isTrue();

            press(root, KeyCode.Z, false);
            assertThat(redo.getText()).isEqualTo("Redo Change thread");
            assertThat(undo.isDisable()).isTrue();
            press(root, MAC ? KeyCode.Z : KeyCode.Y, MAC);
            assertThat(redo.isDisable()).isTrue();

            text.requestFocus();
            text.insertText(0, "abc");
            press(text, KeyCode.Z, false);
            assertThat(text.getText()).isEmpty();
            assertThat(undo.getText()).isEqualTo("Undo Change thread");
            assertThat(redo.getText()).isEqualTo("Redo Typing");
            press(text, MAC ? KeyCode.Z : KeyCode.Y, MAC);
            assertThat(text.getText()).isEqualTo("abc");
            return null;
        });
    }

    @Test
    void theItemSaysWhatAClickDoesWhileATextFieldHasTheFocus() throws Exception {
        Path file = design();
        FxToolkit.run(() -> {
            Window window = new Window(file);
            window.designs.recolorBlock(0, PecPalette.threads().get(20));
            window.text.requestFocus();
            window.text.insertText(0, "abc");
            assertThat(window.undo.getText()).isEqualTo("Undo Typing");

            window.undo.fire();

            assertThat(window.text.getText()).isEmpty();
            assertThat(window.undo.getText()).isEqualTo("Undo Change thread");
            window.undo.fire();
            assertThat(window.redo.getText()).isEqualTo("Redo Typing");
            assertThat(window.designs.redoNameProperty().get()).isEqualTo("Change thread");
            window.redo.fire();
            assertThat(window.text.getText()).isEqualTo("abc");
            assertThat(window.redo.getText()).isEqualTo("Redo Change thread");
            return null;
        });
    }

    @Test
    void whileADialogIsOpenOnePressUndoesOneThingAndTheDesignStays() throws Exception {
        Path file = design();
        FxToolkit.run(() -> {
            Window window = new Window(file);
            window.designs.recolorBlock(0, PecPalette.threads().get(20));
            TextField field = new TextField();
            Stage dialog = new Stage();
            dialog.setScene(new Scene(new VBox(field)));
            dialog.setOpacity(0);
            dialog.setX(-9000);
            dialog.setY(-9000);
            dialog.show();
            try {
                field.requestFocus();
                field.replaceText(0, 0, "abc");
                field.insertText(0, "xy");

                // As the system menu of a Mac does, where the field and the item get the same press.
                press(field, KeyCode.Z, false);
                window.undo.fire();

                assertThat(field.getText()).isEqualTo("abc");
                field.undo();
                assertThat(window.undo.getText()).isEqualTo("Undo");
                assertThat(window.undo.isDisable()).isTrue();
                window.undo.fire();
                assertThat(window.designs.undoNameProperty().get()).isEqualTo("Change thread");
            } finally {
                dialog.hide();
            }
            assertThat(window.undo.getText()).isEqualTo("Undo Change thread");
            assertThat(window.undo.isDisable()).isFalse();
            return null;
        });
    }

    private Path design() throws Exception {
        return Files.write(folder.resolve("rose.pes"), new byte[] {1});
    }

    /** The menu with a text field beside it, and an open design. Made on the thread of JavaFX. */
    private static final class Window {
        final DesignViewModel designs;
        final TextField text = new TextField();
        final MenuItem undo;
        final MenuItem redo;

        Window(Path file) {
            StitchPlan plan = new StitchPlan(List.of(new StitchBlock(PecPalette.threads().get(1),
                    List.of(new Command.Jump(new Point(0, 0)), new Command.Stitch(new Point(0, 2))))));
            designs = new DesignViewModel(_ -> new DecodedDesign(plan, "", List.of()), Runnable::run, Runnable::run);
            Stage stage = new Stage();
            Menu edit = EditMenu.create(stage, designs, arranging(designs));
            VBox root = new VBox(new MenuBar(edit), text);
            stage.setScene(new Scene(root));
            root.applyCss();
            undo = edit.getItems().getFirst();
            redo = edit.getItems().get(1);
            designs.open(file);
        }
    }

    private static ArrangeViewModel arranging(DesignViewModel designs) {
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        return new ArrangeViewModel(designs, new Outlines(designs, Runnable::run, Runnable::run), machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
    }

    private static void press(Node target, KeyCode key, boolean shift) {
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, shift, !MAC, false, MAC));
    }
}
