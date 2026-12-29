// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.util.concurrent.Executor;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

/**
 * The area on the right. What is done with the picked part comes first, then the checks and the list of parts, then
 * what concerns the whole design, and the facts last. It scrolls back to the top when a part is picked elsewhere.
 */
final class PropertiesArea extends ScrollPane {
    PropertiesArea(DesignViewModel designs, MachineViewModel machines, SettingsStore store, Executor background) {
        DesignFacts facts = new DesignFacts(designs, machines, background);
        RecolorSection recolor = new RecolorSection(designs, store);
        ThreadOrderSection order = new ThreadOrderSection(designs, background);
        Label title = new Label("Properties");
        title.getStyleClass().add("area-title");
        VBox content = new VBox(title, facts.none(), recolor.picked(), facts.checks(), order.node(),
                facts.parts(), recolor.all(), facts.facts(), facts.machine());
        content.getStyleClass().add("area");
        setContent(content);
        ScrollAreas.keyboard(this, "Properties");
        ScrollAreas.followFocus(this);
        designs.selectedBlockProperty().addListener((_, _, block) -> {
            if (block.intValue() != DesignViewModel.NO_BLOCK && !facts.onPartList() && !order.onSwitch()) {
                setVvalue(0);
            }
        });
    }
}
