// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.scene.Node;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * The area on the right, with a tab for each job. It only puts the tabs together. The threads are open at first. When
 * a design that was just opened has an error or a warning, the check opens, unless the person has used the panel or
 * picked a part in the meantime.
 */
final class PropertiesArea extends VBox {
    /** Whether the design is new and its first check hasn't been looked at. */
    private boolean opening;

    PropertiesArea(DesignViewModel designs, MachineViewModel machines, SettingsStore store, Executor background) {
        DesignFacts facts = new DesignFacts(designs, machines, background);
        RecolorSection recolor = new RecolorSection(designs, store);
        ThreadsTab threads = new ThreadsTab(facts, recolor, new ThreadOrderSection(designs, background));
        CheckTab check = new CheckTab(designs, facts, recolor);
        SideTabs tabs = new SideTabs(List.of(threads, check), threads);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        getChildren().add(tabs);
        tabs.onChosen(() -> opening = false);
        designs.selectedBlockProperty().addListener((_, _, _) -> opening = false);
        designs.designProperty().addListener(_ -> {
            // Read, so that the listener hears of the next design too.
            designs.designProperty().get();
            opening = true;
        });
        check.onChecked(() -> {
            if (opening && check.hasProblem() && !holdsFocus()) {
                tabs.open(check);
            }
            opening = false;
        });
    }

    private boolean holdsFocus() {
        Node focused = getScene() == null ? null : getScene().getFocusOwner();
        while (focused != null && focused != this) {
            focused = focused.getParent();
        }
        return focused == this;
    }
}
