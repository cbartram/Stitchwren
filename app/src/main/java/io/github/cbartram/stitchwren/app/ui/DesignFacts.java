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
 * The facts about the plan, what the check of it found, its threads and the machine, in the properties area.
 */
final class DesignFacts extends VBox {
    /** Held here, because the view models it watches only hold it through its listeners. */
    private final DesignFactsViewModel model;

    DesignFacts(DesignViewModel designs, MachineViewModel machines, Executor background) {
        model = new DesignFactsViewModel(designs, machines, background, Platform::runLater);
        getStyleClass().add("section");
        getStylesheets().add(DesignFacts.class.getResource("design-facts.css").toExternalForm());

        Label none = new Label("No design is open.");
        none.getStyleClass().add("hint");
        VBox facts = new VBox();
        facts.getStyleClass().add("section");

        Label status = new Label();
        status.getStyleClass().add("hint");
        status.setWrapText(true);
        status.textProperty().bind(model.checkStatusProperty());
        status.accessibleTextProperty().bind(model.checkStatusProperty());
        showWhen(status, model.checkStatusProperty().isNotEmpty());
        FindingList findings = new FindingList(finding -> FixViews.button(finding,
                () -> model.checkedPlanProperty().get(), machines::unit, designs, background));
        VBox checks = new VBox(heading("Checks"), status, findings, FixViews.undo(designs));
        checks.getStyleClass().add("part");

        ThreadList threads = new ThreadList(designs);
        VBox threadPart = new VBox(heading("Threads"), threads);
        threadPart.getStyleClass().add("part");

        VBox machine = new VBox();
        machine.getStyleClass().add("section");

        var open = Bindings.createBooleanBinding(() -> !model.factsProperty().get().isEmpty(), model.factsProperty());
        showWhen(facts, open);
        showWhen(checks, open);
        showWhen(threadPart, open);
        showWhen(none, open.not());

        model.factsProperty().addListener((_, _, next) -> show(facts, next));
        model.machineFactsProperty().addListener((_, _, next) -> show(machine, next));
        model.findingsProperty().addListener((_, _, next) -> findings.show(next));
        model.threadsProperty().addListener((_, _, next) -> threads.show(next));
        show(facts, model.factsProperty().get());
        show(machine, model.machineFactsProperty().get());
        findings.show(model.findingsProperty().get());
        threads.show(model.threadsProperty().get());
        getChildren().addAll(none, facts, checks, threadPart, machine);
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
