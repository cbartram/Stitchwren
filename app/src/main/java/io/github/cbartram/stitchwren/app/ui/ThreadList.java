// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel.ThreadRow;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

/**
 * The parts of the plan in the properties area, one row for each with its thread. It grows with the plan up to a few rows and
 * scrolls from there.
 */
final class ThreadList extends ListView<ThreadRow> {
    private static final double ROW_HEIGHT = 48;
    private static final double MOST_ROWS = 6;

    private final BlockList<ThreadRow> blocks;

    ThreadList(DesignViewModel designs) {
        getStyleClass().add("thread-list");
        setAccessibleText("List of parts");
        setFixedCellSize(ROW_HEIGHT);
        setCellFactory(_ -> new Row());
        // Later, because a click is still telling the list about itself.
        // A part that was picked elsewhere leaves the area around the list where it is.
        blocks = new BlockList<>(this, designs, () -> Platform.runLater(() -> {
            if (isFocused()) {
                reveal();
            }
        }));
        // The list may be taller than the pane around it, so getting the focus shows the selected row.
        focusedProperty().addListener((_, _, focused) -> {
            if (focused) {
                Platform.runLater(() -> Platform.runLater(this::reveal));
            }
        });
    }

    void show(List<ThreadRow> rows) {
        // Half a row more shows that the list goes on.
        double height = rows.size() > MOST_ROWS ? (MOST_ROWS + 0.5) * ROW_HEIGHT : rows.size() * ROW_HEIGHT;
        double border = snappedTopInset() + snappedBottomInset();
        setMinHeight(height + Math.max(border, 6));
        setPrefHeight(height + Math.max(border, 6));
        blocks.show(rows);
    }

    /** Scrolls the area around the list, which may show only a part of it, so that the selected row is in sight. */
    private void reveal() {
        int selected = getSelectionModel().getSelectedIndex();
        Parent parent = getParent();
        while (parent != null && !(parent instanceof ScrollPane)) {
            parent = parent.getParent();
        }
        if (selected < 0 || !(parent instanceof ScrollPane area)) {
            return;
        }
        area.layout();
        layout();
        lookupAll(".list-cell").stream()
                .filter(node -> node instanceof ListCell<?> cell && cell.getIndex() == selected && cell.isVisible())
                .findFirst()
                .ifPresent(cell -> ScrollAreas.reveal(area, cell));
    }

    private static final class Row extends ListCell<ThreadRow> {
        private final Rectangle swatch = new Rectangle(16, 30);
        private final Label name = new Label();
        private final Label stitches = new Label();
        private final HBox box;

        private Row() {
            swatch.getStyleClass().add("swatch");
            swatch.setArcWidth(5);
            swatch.setArcHeight(5);
            stitches.getStyleClass().add("chip-detail");
            VBox text = new VBox(name, stitches);
            text.setMinWidth(0);
            box = new HBox(8, swatch, text);
            box.getStyleClass().add("thread-row");
            // A long name is cut short instead of making the list scroll sideways.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(ThreadRow row, boolean isEmpty) {
            super.updateItem(row, isEmpty);
            if (isEmpty || row == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            swatch.setFill(Color.rgb(row.rgb() >> 16 & 0xFF, row.rgb() >> 8 & 0xFF, row.rgb() & 0xFF));
            name.setText(row.number() + ". " + row.name());
            stitches.setText(row.stitches());
            setGraphic(box);
            setAccessibleText("Part " + row.number() + " of " + getListView().getItems().size() + ", " + row.name()
                    + ", " + row.stitches());
        }
    }
}
