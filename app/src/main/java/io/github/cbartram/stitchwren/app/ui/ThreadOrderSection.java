// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/**
 * The switch for sewing with fewer thread changes, and what it saves. It takes no room while it is off, there is
 * nothing to save and the keyboard isn't on the switch.
 */
final class ThreadOrderSection {
    /** Held here, because the view models it watches only hold it through its listeners. */
    private final ThreadOrderViewModel model;
    private final CheckBox fewer = new CheckBox("Fewer thread changes");
    private final VBox box;
    private final Label why;

    ThreadOrderSection(DesignViewModel designs, Executor background, ObservableValue<LengthUnit> unit) {
        model = new ThreadOrderViewModel(designs, background, Platform::runLater, unit);
        Label savings = ThreadViews.wrapped("");
        savings.textProperty().bind(model.savingsProperty());
        Label hint = ThreadViews.wrapped("Only parts that lie well apart change places. Leave this off for "
                + "appliqué, because the fabric that you lay on can cover parts of another design.", "hint");
        Label stops = ThreadViews.wrapped("Stops that may be needed, as for appliqué, are kept.", "hint");
        stops.visibleProperty().bind(model.keepsStopsProperty());
        stops.managedProperty().bind(stops.visibleProperty());
        fewer.setWrapText(true);
        fewer.setSelected(model.onProperty().get());
        model.onProperty().addListener((_, _, on) -> fewer.setSelected(on));
        fewer.setOnAction(_ -> model.set(fewer.isSelected()));
        box = new VBox(fewer, savings, hint, stops);
        box.getStyleClass().add("part");
        box.getStylesheets().add(ThreadOrderSection.class.getResource("design-facts.css").toExternalForm());
        box.visibleProperty().bind(model.onProperty()
                .or(model.savingsProperty().isNotEmpty())
                .or(fewer.focusedProperty()));
        box.managedProperty().bind(box.visibleProperty());
        why = ThreadViews.wrapped("", "hint");
        why.textProperty().bind(model.whyNotProperty());
        why.getStyleClass().add("why-not");
        why.getStylesheets().add(ThreadOrderSection.class.getResource("design-facts.css").toExternalForm());
        why.visibleProperty().bind(model.whyNotProperty().isNotEmpty());
        why.managedProperty().bind(why.visibleProperty());
        // A screen reader gets to the switch with the keyboard, and never to the hints around it.
        fewer.accessibleHelpProperty().bind(Bindings.when(model.keepsStopsProperty())
                .then(hint.getText() + " " + stops.getText())
                .otherwise(hint.getText()));
        fewer.accessibleTextProperty().bind(model.savingsProperty().map(text -> "Fewer thread changes. " + text));
    }

    Node node() {
        return box;
    }

    /** The line that says why there is nothing to switch. It takes no room without one. */
    Node why() {
        return why;
    }

    ThreadOrderViewModel model() {
        return model;
    }

    /** Puts the focus on the switch, which shows the section also when there is nothing to save. */
    void focusSwitch() {
        fewer.requestFocus();
    }
}
