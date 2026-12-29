// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.ColorDifference;
import io.github.cbartram.stitchwren.app.recolor.Recolor;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Shows what matching would do to every thread, before anything changes.
 */
final class MatchPreviewPane extends VBox {
    private final Map<ThreadColor, ThreadColor> machine;

    MatchPreviewPane(ChartMatch match) {
        getStyleClass().add("recolor-dialog");
        StitchPlan after = Recolor.NONE.swapped(match.before(), match.swaps()).apply(match.before());
        machine = MachineScreen.of(after).orElse(Map.of());
        long changing = match.rows().stream().filter(row -> !row.from().equals(row.to())).count();
        String summary = changing == 0 ? "Every thread is in this chart already. Nothing would change."
                : changing + " of " + match.rows().size() + " threads would change. Nothing changes until you apply.";

        ListView<ChartMatch.Row> rows = new ListView<>();
        rows.getItems().setAll(match.rows());
        rows.setCellFactory(_ -> new Cell());
        rows.setAccessibleText("Each thread before and after");
        rows.setPrefSize(440, 340);
        rows.setMinHeight(120);
        VBox.setVgrow(rows, Priority.ALWAYS);
        getChildren().addAll(ThreadViews.wrapped(summary), rows);
    }

    /** What to know about one row beyond its two threads. */
    private List<String> notes(ChartMatch.Row row) {
        List<String> notes = new ArrayList<>();
        row.closest().ifPresent(closest -> notes.add(
                "The closest was " + ThreadViews.spoken(closest) + ", which another thread got."));
        ThreadColor shown = machine.get(row.to());
        if (shown != null && ColorDifference.clearly(row.to().rgb(), shown.rgb())) {
            notes.add("The machine screen shows " + ThreadViews.spoken(shown) + ".");
        }
        return notes;
    }

    private static String blocks(ChartMatch.Row row) {
        String numbers = row.blocks().stream()
                .map(block -> String.valueOf(block + 1))
                .collect(Collectors.joining(", "));
        return (row.blocks().size() == 1 ? "Part " : "Parts ") + numbers;
    }

    private final class Cell extends ListCell<ChartMatch.Row> {
        private Cell() {
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(ChartMatch.Row row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            VBox box = new VBox(ThreadViews.wrapped(blocks(row), "thread-detail"),
                    ThreadViews.row(row.from(), "Before: " + DesignFactsViewModel.threadName(row.from())),
                    ThreadViews.row(row.to(), "After: " + DesignFactsViewModel.threadName(row.to())));
            box.getStyleClass().add("recolor-group");
            List<String> notes = notes(row);
            notes.forEach(note -> box.getChildren().add(ThreadViews.wrapped(note, "thread-detail")));
            setGraphic(box);
            setAccessibleText(blocks(row) + ". Before " + ThreadViews.spoken(row.from()) + ". After "
                    + ThreadViews.spoken(row.to()) + ". " + String.join(" ", notes));
        }
    }
}
