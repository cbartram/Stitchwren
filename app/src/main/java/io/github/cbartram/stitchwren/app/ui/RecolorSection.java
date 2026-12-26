// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.beans.binding.Bindings;
import javafx.scene.layout.VBox;

/**
 * The place for the recolor controls in the properties area. It takes no room while it is empty.
 */
final class RecolorSection extends VBox implements MenuSource {
    RecolorSection() {
        getStyleClass().add("section");
        visibleProperty().bind(Bindings.isNotEmpty(getChildren()));
        managedProperty().bind(visibleProperty());
    }
}
