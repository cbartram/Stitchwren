// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel.Action;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Stream;
import javafx.scene.control.SeparatorMenuItem;
import java.util.Set;
import java.util.WeakHashMap;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * The Edit menu with undo and redo, and with what is done to the picked designs. Undo and redo say what they do.
 * While the text field that has the focus has something to undo, that is the typing, and otherwise the named step of
 * the design. While a dialog is open, the design stays as it is. A press of a shortcut in a text field belongs to
 * that field alone.
 */
final class EditMenu {
    private final Stage stage;
    private final DesignViewModel designs;
    private final KeyCombination undoKeys = KeyCombination.valueOf("Shortcut+Z");
    private final KeyCombination redoKeys = KeyCombination.valueOf(
            System.getProperty("os.name").startsWith("Mac") ? "Shortcut+Shift+Z" : "Shortcut+Y");
    private final MenuItem undo = new MenuItem();
    private final MenuItem redo = new MenuItem();
    private final InvalidationListener changed = _ -> show();
    private final ArrangeViewModel arrange;
    private final KeyCombination duplicateKeys = KeyCombination.valueOf("Shortcut+D");
    private final KeyCombination pickAllKeys = KeyCombination.valueOf("Shortcut+A");
    private final Map<Action, MenuItem> arranging = new EnumMap<>(Action.class);
    private final Set<Window> watched = Collections.newSetFromMap(new WeakHashMap<>());
    /** The text field whose history the items follow, or null. */
    private TextInputControl followed;
    /**
     * Whether a press of one of the shortcuts just came to a text field, which acts on it by itself. The system menu of
     * a Mac may run the item for the same press.
     */
    private boolean textHasThePress;

    private EditMenu(Stage stage, DesignViewModel designs, ArrangeViewModel arrange) {
        this.stage = stage;
        this.designs = designs;
        this.arrange = arrange;
    }

    static Menu create(Stage stage, DesignViewModel designs, ArrangeViewModel arrange) {
        return new EditMenu(stage, designs, arrange).menu();
    }

    private Menu menu() {
        undo.setAccelerator(undoKeys);
        undo.setOnAction(_ -> undo());
        redo.setAccelerator(redoKeys);
        redo.setOnAction(_ -> redo());
        undo.getProperties().put(NumberField.ABOUT_TYPING, true);
        redo.getProperties().put(NumberField.ABOUT_TYPING, true);
        undo.setMnemonicParsing(false);
        redo.setMnemonicParsing(false);
        // A change listener, because an invalidation listener fires only once while nobody reads the property.
        designs.undoNameProperty().addListener((_, _, _) -> show());
        designs.redoNameProperty().addListener((_, _, _) -> show());
        watch(stage);
        Window.getWindows().forEach(this::watch);
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                change.getAddedSubList().forEach(this::watch);
            }
            show();
        });
        show();
        Menu menu = new Menu("Edit", null, undo, redo, new SeparatorMenuItem(),
                item(Action.DUPLICATE, duplicateKeys), item(Action.TAKE_OUT, null),
                item(Action.PICK_ALL, pickAllKeys), new SeparatorMenuItem(),
                item(Action.TURN, null), item(Action.MIRROR_ACROSS, null), item(Action.MIRROR_DOWN, null),
                item(Action.CENTER, null), item(Action.FIT, null), new SeparatorMenuItem(),
                item(Action.FIRST, null), item(Action.LAST, null));
        arrange.panelProperty().addListener(_ -> showArranging());
        showArranging();
        return menu;
    }

    /**
     * An entry about the designs. Taking out has no key here, because a system menu would take Delete away from every
     * text field. The list of designs handles it.
     */
    private MenuItem item(Action action, KeyCombination keys) {
        MenuItem item = new MenuItem(action.title());
        item.setAccelerator(keys);
        item.setOnAction(_ -> arrange(action));
        arranging.put(action, item);
        return item;
    }

    private void showArranging() {
        ArrangeViewModel.Panel panel = arrange.panel();
        arranging.forEach((action, item) -> item.setDisable(panel.off().containsKey(action)));
    }

    private void arrange(Action action) {
        if (textHasThePress || dialogOpen()) {
            return;
        }
        TextInputControl text = focusedText();
        if (action == Action.PICK_ALL && text != null) {
            text.selectAll();
        } else {
            arrange.run(action);
        }
    }

    private void watch(Window window) {
        if (!watched.add(window)) {
            return;
        }
        window.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (Stream.of(undoKeys, redoKeys, duplicateKeys, pickAllKeys).anyMatch(keys -> keys.match(event))
                    && focusOwner(window) instanceof TextInputControl) {
                textHasThePress = true;
                Platform.runLater(() -> textHasThePress = false);
            }
        });
        window.focusedProperty().addListener((_, _, _) -> show());
        window.sceneProperty().addListener((_, _, scene) -> watch(scene));
        watch(window.getScene());
    }

    private void watch(Scene scene) {
        if (scene != null) {
            scene.focusOwnerProperty().addListener((_, _, _) -> show());
            show();
        }
    }

    private void undo() {
        if (textHasThePress) {
            return;
        }
        TextInputControl text = focusedText();
        if (text != null && text.isUndoable()) {
            text.undo();
        } else if (!dialogOpen()) {
            designs.undo();
        }
    }

    private void redo() {
        if (textHasThePress) {
            return;
        }
        TextInputControl text = focusedText();
        if (text != null && text.isRedoable()) {
            text.redo();
        } else if (!dialogOpen()) {
            designs.redo();
        }
    }

    /** Names both items after what they would do now. */
    private void show() {
        TextInputControl text = focusedText();
        if (text != followed) {
            if (followed != null) {
                followed.undoableProperty().removeListener(changed);
                followed.redoableProperty().removeListener(changed);
            }
            followed = text;
            if (text != null) {
                text.undoableProperty().addListener(changed);
                text.redoableProperty().addListener(changed);
            }
        }
        boolean dialog = dialogOpen();
        // Both are read each time, so that the listeners on them hear of the next change.
        boolean typingToUndo = text != null && text.isUndoable();
        boolean typingToRedo = text != null && text.isRedoable();
        String undoStep = designs.undoNameProperty().get();
        String redoStep = designs.redoNameProperty().get();
        name(undo, "Undo", typingToUndo, dialog ? null : undoStep);
        name(redo, "Redo", typingToRedo, dialog ? null : redoStep);
    }

    private static void name(MenuItem item, String verb, boolean typing, String step) {
        String what = typing ? "Typing" : step;
        item.setText(what == null ? verb : verb + " " + what);
        item.setDisable(what == null);
    }

    private boolean dialogOpen() {
        return Window.getWindows().stream()
                .anyMatch(window -> window instanceof Stage && window != stage && window.isShowing());
    }

    /** The text field that has the focus, in the dialog that is open or else in the main window, or null. */
    private TextInputControl focusedText() {
        Window front = stage;
        for (Window window : Window.getWindows()) {
            if (window instanceof Stage && window != stage && window.isShowing()) {
                front = window;
                if (window.isFocused()) {
                    break;
                }
            }
        }
        return focusOwner(front) instanceof TextInputControl text ? text : null;
    }

    private static Node focusOwner(Window window) {
        return window.getScene() == null ? null : window.getScene().getFocusOwner();
    }
}
