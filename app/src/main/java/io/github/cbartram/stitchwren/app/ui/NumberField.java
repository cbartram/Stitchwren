// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;

/**
 * One number of the picked design. A typed value is taken with Enter or when the focus leaves, Escape brings the shown
 * one back, and the up and down keys change it in small steps. While nothing was typed, undo and redo are those of the
 * design.
 */
final class NumberField extends VBox {
    private static final KeyCombination UNDO = KeyCombination.valueOf("Shortcut+Z");
    private static final KeyCombination REDO = KeyCombination.valueOf(
            System.getProperty("os.name").startsWith("Mac") ? "Shortcut+Shift+Z" : "Shortcut+Y");

    /** A menu entry with this property is about the typing itself, so the typed text is not taken before it. */
    static final String ABOUT_TYPING = "stitchwren.aboutTyping";

    private final ArrangeViewModel arrange;
    private final DesignViewModel designs;
    private final ArrangeViewModel.Measure measure;
    private final TextField field = new TextField();
    private String shown = "";
    /** The designs that the shown number is about. */
    private Set<ObjectId> target = Set.of();

    NumberField(ArrangeViewModel arrange, DesignViewModel designs, ArrangeViewModel.Measure measure) {
        this.arrange = arrange;
        this.designs = designs;
        this.measure = measure;
        Label title = new Label(measure.title());
        title.getStyleClass().add("hint");
        title.setLabelFor(field);
        field.setPrefColumnCount(6);
        field.setAccessibleText(measure.title());
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        field.getProperties().put(BooleanSupplier.class, (BooleanSupplier) this::typed);
        field.getProperties().put(NumberField.class, (Runnable) this::take);
        field.focusedProperty().addListener((_, _, focused) -> {
            if (!focused) {
                take();
            }
        });
        getChildren().addAll(title, field);
        managedProperty().bind(visibleProperty());
    }

    TextField field() {
        return field;
    }

    /**
     * Takes what is being typed into the number field that has the focus, as Enter does. Whatever is about to act on
     * the layout calls this first, so that it acts on what the person sees.
     */
    static void takeTyped(Scene scene) {
        if (scene != null && scene.getFocusOwner() instanceof TextField focused
                && focused.getProperties().get(NumberField.class) instanceof Runnable take) {
            take.run();
        }
    }

    /**
     * Whether Escape has something to take back in a text field: what was typed into a number field and not taken, or
     * any text in another one.
     */
    static boolean takesBack(TextInputControl text) {
        return text.getProperties().get(BooleanSupplier.class) instanceof BooleanSupplier typed ? typed.getAsBoolean()
                : !text.getText().isEmpty();
    }

    /**
     * Shows the number of these designs. Null hides the field. What was typed for other designs and not taken yet is
     * handed back, to be applied to those.
     */
    Runnable show(String text, Set<ObjectId> picked) {
        Runnable left = () -> { };
        boolean others = !picked.equals(target);
        String next = text == null ? "" : text;
        if (others && typed()) {
            String typedText = field.getText();
            Set<ObjectId> before = target;
            left = () -> arrange.type(measure, typedText, before);
        }
        if (others || !next.equals(shown)) {
            shown = next;
            target = picked;
            field.setText(next);
        }
        setVisible(text != null);
        return left;
    }

    private boolean typed() {
        return !field.getText().equals(shown);
    }

    private void take() {
        if (typed()) {
            String text = field.getText();
            field.setText(shown);
            arrange.type(measure, text, target);
        }
    }

    /** Whether the press is for a menu, such as the one to save, and not for the text. */
    private static boolean forMenu(KeyEvent event) {
        KeyCode code = event.getCode();
        return code == KeyCode.F11 || event.isShortcutDown() && !code.isModifierKey() && !code.isNavigationKey()
                && !EnumSet.of(KeyCode.A, KeyCode.C, KeyCode.V, KeyCode.X, KeyCode.Z, KeyCode.Y, KeyCode.BACK_SPACE,
                        KeyCode.DELETE).contains(code);
    }

    private void key(KeyEvent event) {
        if (forMenu(event)) {
            // Not consumed, so that the menu still gets it.
            take();
            return;
        }
        if (event.getCode() == KeyCode.ENTER) {
            take();
            field.selectAll();
        } else if (event.getCode() == KeyCode.ESCAPE) {
            field.setText(shown);
            field.selectAll();
        } else if (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN) {
            String text = field.getText();
            field.setText(shown);
            arrange.step(measure, text, event.getCode() == KeyCode.UP ? 1 : -1, event.isShiftDown(), target);
            field.selectAll();
        } else if (!typed() && UNDO.match(event)) {
            designs.undo();
        } else if (!typed() && REDO.match(event)) {
            designs.redo();
        } else {
            return;
        }
        event.consume();
    }
}
