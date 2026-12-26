// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel.Fact;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/**
 * What the properties area says about the plan: its facts, what the check of it found, its parts and the machine.
 * {@link PropertiesArea} puts them in order.
 */
final class DesignFacts {
    /** Held here, because the view models it watches only hold it through its listeners. */
    private final DesignFactsViewModel model;
    private final Label none = new Label("No design is open.");
    private final VBox facts = new VBox();
    private final VBox checks;
    private final VBox parts;
    private final ThreadList list;
    private final VBox machine = new VBox();

    DesignFacts(DesignViewModel designs, MachineViewModel machines, Executor background) {
        model = new DesignFactsViewModel(designs, machines, background, Platform::runLater);
        none.getStyleClass().add("hint");
        facts.getStyleClass().add("section");

        Label status = new Label();
        status.getStyleClass().add("hint");
        status.setWrapText(true);
        status.textProperty().bind(model.checkStatusProperty());
        status.accessibleTextProperty().bind(model.checkStatusProperty());
        showWhen(status, model.checkStatusProperty().isNotEmpty());
        FindingList findings = new FindingList(finding -> FixViews.button(finding,
                () -> model.checkedPlanProperty().get(), machines::unit, designs, background));
        checks = new VBox(heading("Checks"), status, findings, FixViews.undo(designs));
        checks.getStyleClass().add("part");

        list = new ThreadList(designs);
        parts = new VBox(heading("Parts"), list);
        parts.getStyleClass().add("part");

        machine.getStyleClass().add("section");

        var open = Bindings.createBooleanBinding(() -> !model.factsProperty().get().isEmpty(), model.factsProperty());
        showWhen(facts, open);
        showWhen(checks, open);
        showWhen(parts, open);
        showWhen(none, open.not());

        model.factsProperty().addListener((_, _, next) -> show(facts, next));
        model.machineFactsProperty().addListener((_, _, next) -> show(machine, next));
        model.findingsProperty().addListener((_, _, next) -> findings.show(next));
        model.threadsProperty().addListener((_, _, next) -> list.show(next));
        show(facts, model.factsProperty().get());
        show(machine, model.machineFactsProperty().get());
        findings.show(model.findingsProperty().get());
        list.show(model.threadsProperty().get());
        String stylesheet = DesignFacts.class.getResource("design-facts.css").toExternalForm();
        for (VBox box : List.of(facts, checks, parts, machine)) {
            box.getStylesheets().add(stylesheet);
        }
    }

    Node none() {
        return none;
    }

    Node facts() {
        return facts;
    }

    Node checks() {
        return checks;
    }

    Node parts() {
        return parts;
    }

    /** Whether the keyboard is on the list of parts. */
    boolean onPartList() {
        return list.isFocused();
    }

    Node machine() {
        return machine;
    }

    private static void showWhen(Node node, javafx.beans.value.ObservableBooleanValue shown) {
        node.visibleProperty().bind(shown);
        node.managedProperty().bind(shown);
    }

    private static Label heading(String text) {
        Label heading = new Label(text);
        heading.getStyleClass().add("part-title");
        return heading;
    }

    private static void show(VBox box, List<Fact> facts) {
        box.getChildren().setAll(facts.stream().map(DesignFacts::fact).toList());
    }

    private static Node fact(Fact fact) {
        Label name = new Label(fact.name());
        name.getStyleClass().add("hint");
        Label value = new Label(fact.value());
        value.setWrapText(true);
        value.setAccessibleText(fact.name() + ": " + fact.value());
        return new VBox(name, value);
    }
}
