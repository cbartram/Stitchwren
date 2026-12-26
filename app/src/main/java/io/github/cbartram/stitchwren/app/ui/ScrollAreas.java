// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.scene.control.ScrollPane;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Sets up a scroll pane that fits its width and can be scrolled without a mouse.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class ScrollAreas {
    /** A scroll pane can't get the focus by itself. With it, the arrow and page keys scroll. */
    static void keyboard(ScrollPane pane, String accessibleName) {
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.setFocusTraversable(true);
        pane.setAccessibleText(accessibleName);
        pane.getStyleClass().add("keyboard-scroll");
    }
}
