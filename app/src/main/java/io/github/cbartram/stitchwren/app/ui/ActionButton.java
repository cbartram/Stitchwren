// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * A button that says why it is off. It only looks off and keeps its place in the order of the keyboard, so that the
 * reason is there without a mouse, and the focus never jumps on to another button, where the next Enter would do
 * something that nobody asked for. Pressing it then only says why.
 */
final class ActionButton extends StackPane {
    private static final PseudoClass OFF = PseudoClass.getPseudoClass("off");
    private static final Duration SHOWN = Duration.seconds(4);

    private final Button button = new Button();
    private final String title;
    private final Tooltip tooltip = new Tooltip();
    private final PauseTransition hide = new PauseTransition(SHOWN);
    private boolean off;

    private ActionButton(String title, Runnable action) {
        this.title = title;
        button.getStyleClass().add("small");
        button.setMnemonicParsing(false);
        button.setOnAction(_ -> {
            if (off) {
                sayWhy();
            } else {
                action.run();
            }
        });
        hide.setOnFinished(_ -> tooltip.hide());
        button.focusedProperty().addListener((_, _, focused) -> {
            if (!focused) {
                tooltip.hide();
            }
        });
        button.setTooltip(tooltip);
        getChildren().add(button);
        say(null);
    }

    static ActionButton words(String text, String title, Runnable action) {
        ActionButton button = new ActionButton(title, action);
        button.button.setText(text);
        return button;
    }

    static ActionButton picture(Node picture, String title, Runnable action) {
        ActionButton button = new ActionButton(title, action);
        button.button.setGraphic(picture);
        button.button.getStyleClass().add("pictured");
        return button;
    }

    /** @param why the button can't do anything, or null when it can */
    void say(String why) {
        off = why != null;
        if (!off) {
            tooltip.hide();
        }
        button.pseudoClassStateChanged(OFF, off);
        tooltip.setText(off ? title + "\n" + why : title);
        button.setAccessibleText(off ? title + ", off. " + why : title);
    }

    Button button() {
        return button;
    }

    /** Shows the reason beside the button, and has a screen reader say it. */
    private void sayWhy() {
        button.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        Window window = button.getScene() == null ? null : button.getScene().getWindow();
        if (window != null && window.isShowing()) {
            Point2D at = button.localToScreen(0, button.getHeight() + 2);
            tooltip.show(button, at.getX(), at.getY());
            hide.playFromStart();
        }
    }
}
