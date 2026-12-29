// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.core.ThreadColor;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * How the recolor controls show a thread: a swatch of its color beside its name and number.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class ThreadViews {
    private static final String STYLESHEET = ThreadViews.class.getResource("recolor.css").toExternalForm();

    static String stylesheet() {
        return STYLESHEET;
    }

    /**
     * A list keeps Enter and Escape to itself. This passes them on, so that they accept and cancel the dialog from
     * there as well.
     */
    static void acceptAndCancelFromLists(DialogPane dialog) {
        dialog.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            boolean enter = event.getCode() == KeyCode.ENTER;
            if (event.getTarget() instanceof ListView<?> && (enter || event.getCode() == KeyCode.ESCAPE)) {
                dialog.getButtonTypes().stream()
                        .filter(type -> enter == (type.getButtonData() == ButtonBar.ButtonData.OK_DONE))
                        .findFirst()
                        .ifPresent(type -> ((Button) dialog.lookupButton(type)).fire());
                event.consume();
            }
        });
    }

    /** The name, and the brand and number when there are any. This is also what a screen reader says. */
    static String spoken(ThreadColor thread) {
        String name = DesignFactsViewModel.threadName(thread);
        String number = number(thread);
        return number.isEmpty() ? name : name + ", " + number;
    }

    static String number(ThreadColor thread) {
        if (thread.code().isBlank()) {
            return thread.brand();
        }
        return thread.brand().isBlank() ? "number " + thread.code() : thread.brand() + " " + thread.code();
    }

    static Rectangle swatch(ThreadColor thread) {
        Rectangle swatch = new Rectangle(18, 28, Color.rgb(thread.red(), thread.green(), thread.blue()));
        swatch.setArcWidth(5);
        swatch.setArcHeight(5);
        swatch.getStyleClass().add("thread-swatch");
        return swatch;
    }

    static Label wrapped(String text, String... styles) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Label.USE_PREF_SIZE);
        label.getStyleClass().addAll(styles);
        return label;
    }

    /** A swatch with the name over the number and the color code. */
    static HBox row(ThreadColor thread, String name) {
        String number = number(thread);
        VBox text = new VBox(wrapped(name), wrapped(number.isEmpty() ? thread.hex() : number + ", " + thread.hex(),
                "thread-detail"));
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(swatch(thread), text);
        row.getStyleClass().add("thread-row");
        return row;
    }
}
