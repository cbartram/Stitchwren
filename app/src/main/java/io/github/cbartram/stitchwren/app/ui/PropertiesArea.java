// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

/**
 * The area on the right. It holds the facts about the design and the recolor controls, one below the other.
 */
final class PropertiesArea extends ScrollPane implements MenuSource {
    private final RecolorSection recolor = new RecolorSection();

    PropertiesArea(DesignViewModel designs, MachineViewModel machines, Executor background) {
        Label title = new Label("Properties");
        title.getStyleClass().add("area-title");
        VBox content = new VBox(title, new DesignFacts(designs, machines, background), recolor);
        content.getStyleClass().add("area");
        setContent(content);
        ScrollAreas.keyboard(this, "Properties");
    }

    @Override
    public List<MenuItem> fileItems() {
        return recolor.fileItems();
    }

    @Override
    public List<MenuItem> viewItems() {
        return recolor.viewItems();
    }
}
