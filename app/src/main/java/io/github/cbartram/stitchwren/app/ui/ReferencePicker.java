// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.engine.arrange.Reference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;

/** The nine points of a design that a typed position can mean. The tab key stops once, and the arrow keys move. */
final class ReferencePicker extends GridPane {
    private static final List<String> WORDS = List.of("top left", "top middle", "top right", "middle left", "center",
            "middle right", "bottom left", "bottom middle", "bottom right");

    private final List<ToggleButton> points = new ArrayList<>();
    private final Consumer<Reference> chosen;

    ReferencePicker(Reference first, Consumer<Reference> chosen) {
        this.chosen = chosen;
        getStyleClass().add("reference-picker");
        for (Reference reference : Reference.values()) {
            int at = reference.ordinal();
            ToggleButton point = new ToggleButton();
            point.getStyleClass().add("reference-point");
            point.setAccessibleText("Across and down mean the " + WORDS.get(at));
            point.setTooltip(new Tooltip("Across and down mean the " + WORDS.get(at)));
            point.setOnAction(_ -> choose(reference));
            point.addEventFilter(KeyEvent.KEY_PRESSED, event -> key(event, at));
            points.add(point);
            add(point, at % 3, at / 3);
        }
        mark(first);
    }

    private void choose(Reference reference) {
        mark(reference);
        chosen.accept(reference);
    }

    private void mark(Reference reference) {
        for (int i = 0; i < points.size(); i++) {
            points.get(i).setSelected(i == reference.ordinal());
            points.get(i).setFocusTraversable(i == reference.ordinal());
        }
    }

    private void key(KeyEvent event, int at) {
        KeyCode code = event.getCode();
        int next;
        if (code == KeyCode.LEFT) {
            next = at % 3 == 0 ? at : at - 1;
        } else if (code == KeyCode.RIGHT) {
            next = at % 3 == 2 ? at : at + 1;
        } else if (code == KeyCode.UP) {
            next = at < 3 ? at : at - 3;
        } else if (code == KeyCode.DOWN) {
            next = at > 5 ? at : at + 3;
        } else {
            return;
        }
        choose(Reference.values()[next]);
        points.get(next).requestFocus();
        event.consume();
    }
}
