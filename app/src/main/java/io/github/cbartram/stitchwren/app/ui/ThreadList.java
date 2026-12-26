// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel.ThreadRow;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.Bounds;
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
 * The threads of the plan in the properties area, one row for each block. It grows with the plan up to a few rows and
 * scrolls from there.
 */
final class ThreadList extends ListView<ThreadRow> {
    private static final double ROW_HEIGHT = 48;
    private static final double MOST_ROWS = 6;

    private final BlockList<ThreadRow> blocks;

    ThreadList(DesignViewModel designs) {
        getStyleClass().add("thread-list");
        setAccessibleText("Thread list");
        setFixedCellSize(ROW_HEIGHT);
        setCellFactory(_ -> new Row());
        // Later, because a click is still telling the list about itself.
        blocks = new BlockList<>(this, designs, () -> Platform.runLater(this::reveal));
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
        Node content = area.getContent();
        double viewport = area.getViewportBounds().getHeight();
        double range = content.getLayoutBounds().getHeight() - viewport;
        if (viewport <= 0 || range <= 0) {
            return;
        }
        lookupAll(".list-cell").stream()
                .filter(node -> node instanceof ListCell<?> cell && cell.getIndex() == selected && cell.isVisible())
                .findFirst()
                .ifPresent(cell -> {
                    Bounds row = content.sceneToLocal(cell.localToScene(cell.getBoundsInLocal()));
                    double top = area.getVvalue() * range;
                    double wanted = Math.clamp(top, row.getMaxY() - viewport, row.getMinY());
                    if (wanted != top) {
                        area.setVvalue(Math.clamp(wanted / range, 0, 1));
                    }
                });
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
            setAccessibleText("Block " + row.number() + " of " + getListView().getItems().size() + ", " + row.name()
                    + ", " + row.stitches());
        }
    }
}
