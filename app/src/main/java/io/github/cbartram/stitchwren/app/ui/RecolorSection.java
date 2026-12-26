// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.ColorDifference;
import io.github.cbartram.stitchwren.app.recolor.ThreadChart;
import io.github.cbartram.stitchwren.app.recolor.ThreadCsv;
import io.github.cbartram.stitchwren.app.recolor.ThreadListException;
import io.github.cbartram.stitchwren.app.recolor.ThreadListStore;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javafx.beans.InvalidationListener;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/**
 * The recolor controls in the properties area, in two parts: {@link #picked()} changes the thread of the selected part
 * of the design, and {@link #all()} matches all of it to a chart, imports one's own threads and resets. Neither takes
 * room while no design is open.
 */
final class RecolorSection {
    private final DesignViewModel designs;
    private final ThreadListStore store;
    private List<ThreadColor> ownThreads;

    private final VBox picked = new VBox();
    private final VBox all = new VBox();
    private final Label pickedTitle = new Label("Picked part");
    private final Label allTitle = new Label("All threads");
    private final Label noColors = ThreadViews.wrapped("DST files hold no colors, so choose the threads here. "
            + "A PES file keeps your choice as the nearest of 64 colors, and a DST file holds none.", "hint");
    private final VBox selected = new VBox();
    private final Button change = new Button("Change thread…");
    private final ChoiceBox<ThreadChart> charts = new ChoiceBox<>();
    private final Button match = new Button("Preview match…");
    private final Button importList = new Button("Import my threads…");
    private final Button reset = new Button("Reset threads");
    private final Label status = ThreadViews.wrapped("", "hint");
    private final VBox machine = new VBox();

    RecolorSection(DesignViewModel designs, SettingsStore settings) {
        this.designs = designs;
        this.store = new ThreadListStore(settings);
        this.ownThreads = store.load();
        for (VBox box : List.of(picked, all)) {
            box.getStyleClass().add("section");
            box.getStylesheets().add(ThreadViews.stylesheet());
            box.visibleProperty().bind(Bindings.isNotEmpty(box.getChildren()));
            box.managedProperty().bind(box.visibleProperty());
        }

        pickedTitle.getStyleClass().add("part-title");
        allTitle.getStyleClass().add("part-title");
        selected.getStyleClass().add("recolor-group");
        machine.getStyleClass().add("recolor-group");
        Label matchTitle = new Label("Match all parts to");
        matchTitle.setLabelFor(charts);
        charts.setMaxWidth(Double.MAX_VALUE);
        charts.setMinWidth(0);
        VBox matching = new VBox(matchTitle, charts, match, importList, status);
        matching.getStyleClass().add("recolor-group");
        status.managedProperty().bind(status.textProperty().isNotEmpty());

        change.setOnAction(_ -> changeThread());
        match.setOnAction(_ -> previewMatch());
        importList.setOnAction(_ -> importList());
        reset.setOnAction(_ -> {
            // The button turns itself off, so the focus moves on inside the section before it would leave.
            if (reset.isFocused()) {
                (change.isDisabled() ? charts : change).requestFocus();
            }
            designs.resetColors();
        });
        reset.disableProperty().bind(designs.recoloredProperty().not());

        showCharts();
        designs.designProperty().addListener(_ -> status.setText(""));
        designs.planProperty().addListener(_ -> show(matching));
        designs.selectedBlockProperty().addListener(_ -> showSelected());
        show(matching);
    }

    Node picked() {
        return picked;
    }

    Node all() {
        return all;
    }

    private void show(Node matching) {
        StitchPlan plan = designs.planProperty().get();
        if (plan == null || plan.blocks().isEmpty()) {
            picked.getChildren().clear();
            all.getChildren().clear();
            return;
        }
        // The controls stay where they are, so the keyboard focus doesn't get lost after a change.
        if (picked.getChildren().isEmpty()) {
            picked.getChildren().addAll(pickedTitle, selected, change, noColors);
            all.getChildren().addAll(allTitle, matching, reset, machine);
        }
        boolean dst = designs.design()
                .map(design -> design.name().toLowerCase(Locale.ROOT).endsWith(".dst"))
                .orElse(false);
        noColors.setVisible(dst);
        noColors.setManaged(dst);
        showSelected();
        showMachine(plan);
    }

    private void showSelected() {
        StitchPlan plan = designs.planProperty().get();
        int block = designs.selectedBlockProperty().get();
        boolean none = plan == null || block == DesignViewModel.NO_BLOCK || block >= plan.blocks().size();
        change.setDisable(none);
        if (none) {
            change.setAccessibleText(null);
            selected.getChildren().setAll(ThreadViews.wrapped(
                    "Choose a part in the strip below to change its thread.", "hint"));
            return;
        }
        ThreadColor thread = plan.blocks().get(block).thread();
        HBox row = ThreadViews.row(thread, "Part " + (block + 1) + ": " + ThreadStripArea.threadName(thread));
        selected.getChildren().setAll(row);
        change.setAccessibleText("Change thread of part " + (block + 1) + ", " + ThreadViews.spoken(thread));
    }

    /** Lists the threads that the machine will show clearly different from the chosen ones. */
    private void showMachine(StitchPlan plan) {
        machine.getChildren().clear();
        Map<ThreadColor, ThreadColor> shown = MachineScreen.of(plan).orElse(null);
        List<ThreadColor> used = ChartMatch.different(plan);
        if (shown == null) {
            machine.getChildren().add(ThreadViews.wrapped("This design uses " + used.size() + " different threads. "
                    + "A PES file can tell only 64 apart, so give some parts the same thread before saving.", "hint"));
            return;
        }
        for (ThreadColor thread : used) {
            ThreadColor preset = shown.get(thread);
            if (ColorDifference.clearly(thread.rgb(), preset.rgb())) {
                String text = ThreadViews.spoken(thread) + " shows as " + ThreadViews.spoken(preset);
                HBox row = new HBox(ThreadViews.swatch(thread), ThreadViews.swatch(preset), ThreadViews.wrapped(text));
                row.getStyleClass().add("thread-row");
                row.setAccessibleText(text);
                machine.getChildren().add(row);
            }
        }
        if (!machine.getChildren().isEmpty()) {
            machine.getChildren().addFirst(ThreadViews.wrapped("On the machine screen these look different. "
                    + "A PES file can only name Brother's 64 colors.", "hint"));
        }
    }

    private void showCharts() {
        List<ThreadChart> choices = choices();
        charts.getItems().setAll(choices);
        charts.setValue(choices.getLast());
    }

    private List<ThreadChart> choices() {
        List<ThreadChart> choices = new ArrayList<>(List.of(ThreadChart.brother()));
        if (!ownThreads.isEmpty()) {
            choices.add(ThreadChart.own(ownThreads));
        }
        return choices;
    }

    private void changeThread() {
        StitchPlan plan = designs.planProperty().get();
        int block = designs.selectedBlockProperty().get();
        if (plan == null || block == DesignViewModel.NO_BLOCK) {
            return;
        }
        ChangeThreadPane pane = new ChangeThreadPane(plan, block, choices());
        Dialog<ButtonType> dialog = changeDialog(pane);
        if (accepted(dialog, plan)) {
            pane.chosen().ifPresent(thread -> {
                if (pane.allWithThread()) {
                    designs.recolorThread(block, thread);
                } else {
                    designs.recolorBlock(block, thread);
                }
            });
        }
    }

    private Dialog<ButtonType> changeDialog(ChangeThreadPane pane) {
        Dialog<ButtonType> dialog = dialog("Change thread", pane, "Change");
        dialog.getDialogPane().lookupButton(dialog.getDialogPane().getButtonTypes().getFirst())
                .disableProperty().bind(pane.nothingChosen());
        // Later, because the dialog gives its default button the focus after it is shown.
        dialog.setOnShown(_ -> Platform.runLater(() -> Platform.runLater(pane::focusThreads)));
        return dialog;
    }

    private void previewMatch() {
        StitchPlan plan = designs.planProperty().get();
        ThreadChart chart = charts.getValue();
        if (plan == null || chart == null) {
            return;
        }
        ChartMatch.of(plan, chart).ifPresentOrElse(suggestion -> {
            Dialog<ButtonType> dialog = dialog("Match to " + chart.name(), new MatchPreviewPane(suggestion), "Apply");
            dialog.getDialogPane().lookupButton(dialog.getDialogPane().getButtonTypes().getFirst())
                    .setDisable(!suggestion.changesAnything());
            if (accepted(dialog, plan)) {
                designs.applyMatch(suggestion);
            }
        }, () -> alert("This chart has too few threads", "The design uses " + ChartMatch.different(plan).size()
                + " different threads and " + chart.name() + " has " + chart.threads().size()
                + ". Matching would turn different threads into one, so nothing changed. "
                + "Add threads to your list, or first give some parts the same thread."));
    }

    private void importList() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import a CSV file with name, number and color");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("CSV files", "*.csv", "*.CSV", "*.txt"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        File file = chooser.showOpenDialog(picked.getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            ThreadCsv.Imported imported = store.importFile(file.toPath());
            ownThreads = imported.threads();
            showCharts();
            List<String> text = new ArrayList<>();
            text.add("Imported " + ownThreads.size() + (ownThreads.size() == 1 ? " thread." : " threads."));
            text.addAll(imported.notes());
            status.setText(String.join("\n", text));
        } catch (ThreadListException e) {
            status.setText("");
            alert("The thread list wasn't imported", String.join("\n\n", e.problems()));
        }
    }

    private Dialog<ButtonType> dialog(String heading, Node content, String accept) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(picked.getScene().getWindow());
        dialog.setTitle(heading);
        dialog.setResizable(true);
        dialog.getDialogPane().getStylesheets().add(ThreadViews.stylesheet());
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(
                new ButtonType(accept, ButtonBar.ButtonData.OK_DONE), ButtonType.CANCEL);
        ThreadViews.acceptAndCancelFromLists(dialog.getDialogPane());
        return dialog;
    }

    /**
     * Shows the dialog. It closes by itself when the plan that it is about is gone, such as when another design
     * finishes opening, and then says so.
     */
    private boolean accepted(Dialog<ButtonType> dialog, StitchPlan about) {
        InvalidationListener gone = _ -> dialog.close();
        designs.planProperty().addListener(gone);
        boolean accepted = dialog.showAndWait()
                .map(button -> button.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                .orElse(false);
        designs.planProperty().removeListener(gone);
        if (designs.planProperty().get() != about) {
            status.setText("The dialog closed because the design changed. Nothing was done with it.");
            return false;
        }
        return accepted;
    }

    private void alert(String heading, String text) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(picked.getScene().getWindow());
        alert.setTitle(heading);
        alert.setHeaderText(heading);
        Label content = ThreadViews.wrapped(text);
        content.setPrefWidth(420);
        alert.getDialogPane().setContent(content);
        alert.showAndWait();
    }
}
