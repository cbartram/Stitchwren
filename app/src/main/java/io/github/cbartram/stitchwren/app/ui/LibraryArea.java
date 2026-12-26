// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

/**
 * The area on the left, where designs are chosen.
 */
final class LibraryArea extends ScrollPane implements MenuSource {
    LibraryArea(Runnable openFile) {
        VBox content = new VBox();
        content.getStyleClass().add("area");
        Label title = new Label("Library");
        title.getStyleClass().add("area-title");
        Button open = new Button("Open a design…");
        open.setOnAction(_ -> openFile.run());
        open.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label("You can also drop a .pes or .dst file on the window.");
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        content.getChildren().addAll(title, open, hint);
        setContent(content);
        ScrollAreas.keyboard(this, "Library");
    }
}
