// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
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
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Control;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/**
 * The recolor controls, in two parts: {@link #controls()} changes the thread of the picked part and, in a menu, matches
 * all of them to a chart, imports one's own threads and resets. {@link #machine()} lists what the machine shows
 * differently. Neither takes room while no design is open.
 */
final class RecolorSection {
    private final DesignViewModel designs;
    private final ThreadListStore store;
    private List<ThreadColor> ownThreads;

    private final VBox picked = new VBox();
    private final Label noColors = ThreadViews.wrapped("DST files hold no colors, so choose the threads here. "
            + "A PES file keeps your choice as the nearest of 64 colors, and a DST file holds none.", "hint");
    private final VBox selected = new VBox();
    private final Button change = new Button("Change thread…");
    private final MenuButton all = new MenuButton("All threads");
    private final MenuItem importList = new MenuItem("Import my threads…");
    private final MenuItem reset = new MenuItem("Reset threads");
    private final Label status = ThreadViews.wrapped("", "hint");
    private final VBox machine = new VBox();
    private final FlowPane buttons = new FlowPane(6, 6, change, all);
    /** What the last import said, and what a DST file leaves out. */
    private final VBox notes = new VBox();
    /** Whether the window is too short to say which part is picked, which the timeline does too. */
    private boolean compact;

    RecolorSection(DesignViewModel designs, SettingsStore settings) {
        this.designs = designs;
        this.store = new ThreadListStore(settings);
        this.ownThreads = store.load();
        for (VBox box : List.of(picked, notes, machine)) {
            box.getStylesheets().add(ThreadViews.stylesheet());
            box.visibleProperty().bind(Bindings.isNotEmpty(box.getChildren()));
            box.managedProperty().bind(box.visibleProperty());
        }
        picked.getStyleClass().add("section");
        notes.getStyleClass().add("section");
        machine.getStyleClass().add("recolor-group");
        selected.getStyleClass().add("recolor-group");
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());

        change.setOnAction(_ -> changeThread());
        importList.setOnAction(_ -> importList());
        reset.setOnAction(_ -> designs.resetColors());
        reset.disableProperty().bind(designs.recoloredProperty().not());

        showCharts();
        designs.designProperty().addListener(_ -> status.setText(""));
        designs.planProperty().addListener(_ -> show());
        designs.selectedBlockProperty().addListener(_ -> showSelected());
        show();
    }

    Node controls() {
        return picked;
    }

    Node notes() {
        return notes;
    }

    /** Takes less room, for a short window. */
    void compact(boolean next) {
        compact = next;
        for (Control button : List.of(change, all)) {
            button.getStyleClass().remove("small");
            if (next) {
                button.getStyleClass().add("small");
            }
        }
        selected.setVisible(!next);
        selected.setManaged(!next);
    }

    Node machine() {
        return machine;
    }

    private void show() {
        StitchPlan plan = designs.planProperty().get();
        if (plan == null || plan.blocks().isEmpty()) {
            picked.getChildren().clear();
            notes.getChildren().clear();
            machine.getChildren().clear();
            return;
        }
        // The controls stay where they are, so the keyboard focus doesn't get lost after a change.
        if (picked.getChildren().isEmpty()) {
            picked.getChildren().addAll(buttons, selected);
            notes.getChildren().addAll(status, noColors);
        }
        boolean dst = designs.documentProperty().get().objects().stream()
                .anyMatch(object -> switch (object) {
                    case ImportedDesign design -> design.file().format().equals("dst");
                });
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
        change.setTooltip(null);
        if (none) {
            change.setAccessibleText(null);
            selected.getChildren().setAll(ThreadViews.wrapped(
                    "Choose a part in the list or on the timeline to change its thread.", "hint"));
            return;
        }
        ThreadColor thread = plan.blocks().get(block).thread();
        HBox row = ThreadViews.row(thread, "Part " + (block + 1) + ": " + DesignFactsViewModel.threadName(thread));
        selected.getChildren().setAll(row);
        change.setAccessibleText("Change thread of part " + (block + 1) + ", " + ThreadViews.spoken(thread));
        change.setTooltip(new Tooltip("Part " + (block + 1) + ": " + ThreadViews.spoken(thread)));
    }

    /** Lists the threads that the machine will show clearly different from the chosen ones. */
    private void showMachine(StitchPlan plan) {
        machine.getChildren().clear();
        Map<ThreadColor, ThreadColor> shown = MachineScreen.of(plan).orElse(null);
        List<ThreadColor> used = ChartMatch.different(plan);
        if (shown == null) {
            machine.getChildren().add(ThreadViews.wrapped("This layout uses " + used.size() + " different threads. "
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

    /** The menu of what concerns all threads, with an entry for each chart to match to. */
    private void showCharts() {
        all.getItems().clear();
        for (ThreadChart chart : choices()) {
            MenuItem match = new MenuItem("Match all to " + chart.name() + "…");
            match.setMnemonicParsing(false);
            match.setOnAction(_ -> previewMatch(chart));
            all.getItems().add(match);
        }
        all.getItems().addAll(importList, new SeparatorMenuItem(), reset);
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

    private void previewMatch(ThreadChart chart) {
        StitchPlan plan = designs.planProperty().get();
        if (plan == null) {
            return;
        }
        ChartMatch.of(plan, chart).ifPresentOrElse(suggestion -> {
            Dialog<ButtonType> dialog = dialog("Match to " + chart.name(), new MatchPreviewPane(suggestion), "Apply");
            dialog.getDialogPane().lookupButton(dialog.getDialogPane().getButtonTypes().getFirst())
                    .setDisable(!suggestion.changesAnything());
            if (accepted(dialog, plan)) {
                designs.applyMatch(suggestion);
            }
        }, () -> alert("This chart has too few threads", "The layout uses " + ChartMatch.different(plan).size()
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
        Window over = picked.getScene().getWindow();
        File file = SystemDialogs.of(over).open(chooser, over);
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
        boolean accepted = SystemDialogs.of(picked.getScene().getWindow()).ask(dialog)
                .map(button -> button.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                .orElse(false);
        designs.planProperty().removeListener(gone);
        if (designs.planProperty().get() != about) {
            status.setText("The dialog closed because the layout changed. Nothing was done with it.");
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
        SystemDialogs.of(picked.getScene().getWindow()).ask(alert);
    }
}
