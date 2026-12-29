// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.recolor.ColorDifference;
import io.github.cbartram.stitchwren.app.recolor.Recolor;
import io.github.cbartram.stitchwren.app.recolor.ThreadChart;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javafx.beans.binding.BooleanBinding;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.scene.Node;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Asks which thread a block gets. It changes nothing itself.
 */
final class ChangeThreadPane extends VBox {
    private final StitchPlan plan;
    private final int block;
    private final ChoiceBox<ThreadChart> charts = new ChoiceBox<>();
    private final TextField search = new TextField();
    private final ListView<ThreadColor> threads = new ListView<>();
    private final RadioButton all = new RadioButton();
    private final Label machine = ThreadViews.wrapped("", "thread-detail");

    ChangeThreadPane(StitchPlan plan, int block, List<ThreadChart> choices) {
        this.plan = plan;
        this.block = block;
        getStyleClass().add("recolor-dialog");
        ThreadColor current = plan.blocks().get(block).thread();
        charts.getItems().setAll(choices);
        charts.setValue(choices.stream()
                .filter(chart -> chart.threads().contains(current))
                .findFirst()
                .orElse(choices.getFirst()));
        charts.setMaxWidth(Double.MAX_VALUE);
        search.setPromptText("Search by name or number");
        threads.setCellFactory(_ -> new Cell());
        threads.setAccessibleText("Threads");
        threads.setPrefSize(420, 280);
        threads.setMinHeight(90);
        VBox.setVgrow(threads, Priority.ALWAYS);
        getChildren().addAll(
                ThreadViews.wrapped("Part " + (block + 1) + " has " + ThreadViews.spoken(current) + " now."),
                label("Thread chart", charts), charts, label("Search", search), search, threads);

        int same = Recolor.sameThread(plan, block).size();
        if (same > 1) {
            ToggleGroup scope = new ToggleGroup();
            all.setText("All " + same + " parts with this thread");
            all.setToggleGroup(scope);
            all.setSelected(true);
            RadioButton one = new RadioButton("Only part " + (block + 1));
            one.setToggleGroup(scope);
            scope.selectedToggleProperty().addListener(_ -> showMachine());
            getChildren().addAll(all, one);
        }
        getChildren().add(machine);

        // Typing on the list searches it.
        threads.addEventFilter(KeyEvent.KEY_TYPED, this::type);
        charts.valueProperty().addListener(_ -> showThreads());
        search.textProperty().addListener(_ -> showThreads());
        threads.getSelectionModel().selectedItemProperty().addListener(_ -> showMachine());
        showThreads();
        // A list also takes a choice that it doesn't show, which would leave nothing marked.
        if (threads.getItems().contains(current)) {
            threads.getSelectionModel().select(current);
        }
    }

    /** Puts the keyboard on the list, with the chosen thread in view. */
    void focusThreads() {
        threads.requestFocus();
        int chosen = threads.getSelectionModel().getSelectedIndex();
        if (chosen >= 0) {
            threads.getFocusModel().focus(chosen);
            // One thread above it shows that the list goes on upward.
            threads.scrollTo(Math.max(0, chosen - 1));
        }
    }

    private void type(KeyEvent event) {
        String typed = event.getCharacter();
        if (event.isShortcutDown() || typed.isEmpty() || Character.isISOControl(typed.charAt(0))
                // A space on its own selects in a list, and no search starts with one.
                || typed.isBlank() && search.getText().isEmpty()) {
            return;
        }
        search.requestFocus();
        search.setText(search.getText() + typed);
        search.positionCaret(search.getText().length());
        event.consume();
    }

    /** A label that a screen reader says together with what the control holds. */
    private static Label label(String text, Node control) {
        Label label = new Label(text);
        label.setLabelFor(control);
        return label;
    }

    Optional<ThreadColor> chosen() {
        return Optional.ofNullable(threads.getSelectionModel().getSelectedItem());
    }

    /** Whether every block with the same thread changes, and not only the one. */
    boolean allWithThread() {
        return all.isSelected();
    }

    BooleanBinding nothingChosen() {
        return threads.getSelectionModel().selectedItemProperty().isNull();
    }

    private void showThreads() {
        String wanted = search.getText().strip().toLowerCase(Locale.ROOT);
        FilteredList<ThreadColor> found = new FilteredList<>(
                FXCollections.observableList(charts.getValue().threads()),
                thread -> ThreadViews.spoken(thread).toLowerCase(Locale.ROOT).contains(wanted));
        threads.getSelectionModel().clearSelection();
        threads.setItems(found);
        // Typing and then Enter takes the first thread that fits.
        if (!wanted.isEmpty() && !found.isEmpty()) {
            threads.getSelectionModel().select(0);
        }
        showMachine();
    }

    private void showMachine() {
        String text = "";
        ThreadColor thread = threads.getSelectionModel().getSelectedItem();
        if (thread != null) {
            List<Integer> blocks = allWithThread() ? Recolor.sameThread(plan, block) : List.of(block);
            StitchPlan changed = Recolor.NONE.with(plan, blocks, thread).apply(plan);
            text = MachineScreen.of(changed)
                    .map(shown -> shown.get(thread))
                    .filter(preset -> ColorDifference.clearly(thread.rgb(), preset.rgb()))
                    .map(preset -> "The machine screen shows this as " + ThreadViews.spoken(preset) + ".")
                    .orElse("");
        }
        machine.setText(text);
    }

    private static final class Cell extends ListCell<ThreadColor> {
        private Cell() {
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(ThreadColor thread, boolean empty) {
            super.updateItem(thread, empty);
            if (empty || thread == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            setGraphic(ThreadViews.row(thread, DesignFactsViewModel.threadName(thread)));
            setAccessibleText(ThreadViews.spoken(thread));
        }
    }
}
