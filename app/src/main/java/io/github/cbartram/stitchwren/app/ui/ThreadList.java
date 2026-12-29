// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel.ThreadRow;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

/**
 * The parts of the plan, one row for each with its thread. It takes the height that it is given and scrolls.
 */
final class ThreadList extends ListView<ThreadRow> {
    private static final double ROW_HEIGHT = 36;

    private final BlockList<ThreadRow> blocks;

    ThreadList(DesignViewModel designs) {
        getStyleClass().add("thread-list");
        setAccessibleText("List of parts");
        setFixedCellSize(ROW_HEIGHT);
        setCellFactory(_ -> new Row());
        blocks = new BlockList<>(this, designs);
        // Three rows stay in sight in the smallest window, and it never asks the rest to shrink for it.
        setMinHeight(3 * ROW_HEIGHT + 2);
        setPrefHeight(0);
    }

    void show(List<ThreadRow> rows) {
        blocks.show(rows);
    }

    private static final class Row extends ListCell<ThreadRow> {
        private final Rectangle swatch = new Rectangle(16, 24);
        private final Label name = new Label();
        private final Label stitches = new Label();
        private final HBox box;

        private Row() {
            swatch.getStyleClass().add("swatch");
            swatch.setArcWidth(5);
            swatch.setArcHeight(5);
            stitches.getStyleClass().add("chip-detail");
            stitches.setMinWidth(Label.USE_PREF_SIZE);
            name.setMinWidth(0);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            box = new HBox(8, swatch, name, stitches);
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
            // The unit is said once by the timeline, and in full to a screen reader.
            stitches.setText(row.stitches().substring(0, row.stitches().indexOf(' ')));
            setGraphic(box);
            setAccessibleText("Part " + row.number() + " of " + getListView().getItems().size() + ", " + row.name()
                    + ", " + row.stitches());
        }
    }
}
