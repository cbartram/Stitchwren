// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.arrange.Outlines;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * The area on the right, with a tab for each job. It only puts the tabs together. The threads are open at first. The
 * designs open when one is added. When a design that was just opened has an error or a warning, the check opens,
 * unless the person has used the panel or picked a part in the meantime.
 */
final class PropertiesArea extends VBox {
    /** Whether the design is new and its first check hasn't been looked at. */
    private boolean opening;

    private final ArrangeViewModel arrange;

    PropertiesArea(DesignViewModel designs, MachineViewModel machines, SettingsStore store, Executor background,
                   Outlines outlines) {
        DesignFacts facts = new DesignFacts(designs, machines, background);
        RecolorSection recolor = new RecolorSection(designs, store);
        ThreadOrderSection order = new ThreadOrderSection(designs, background, machines.unitProperty());
        ThreadsTab threads = new ThreadsTab(facts, recolor, order);
        CheckTab check = new CheckTab(designs, facts, recolor);
        arrange = new ArrangeViewModel(designs, outlines, machines, order.model());
        SideTabs[] shown = new SideTabs[1];
        DesignsTab arranging = new DesignsTab(arrange, designs, background, () -> {
            shown[0].open(threads);
            // Later, because what was hidden can't take the focus yet.
            Platform.runLater(order::focusSwitch);
        });
        SideTabs tabs = new SideTabs(List.of(arranging, threads, check), threads);
        shown[0] = tabs;
        designs.addedProperty().addListener((_, _, _) -> {
            opening = false;
            tabs.open(arranging);
        });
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

    /** What the tab "Designs" and the menu do with the picked designs. */
    ArrangeViewModel arrange() {
        return arrange;
    }

    private boolean holdsFocus() {
        Node focused = getScene() == null ? null : getScene().getFocusOwner();
        while (focused != null && focused != this) {
            focused = focused.getParent();
        }
        return focused == this;
    }
}
