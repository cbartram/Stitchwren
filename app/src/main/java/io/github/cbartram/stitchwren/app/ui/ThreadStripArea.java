// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

/**
 * The strip along the bottom, with one chip for each block in sewing order. {@link BlockList} holds its selection
 * and keys.
 */
final class ThreadStripArea extends StackPane {
    private static final double CHIP_WIDTH = 168;
    private static final double HEIGHT = 76;

    private final ListView<StitchBlock> chips = new ListView<>();
    private final BlockList<StitchBlock> selection;
    private final Label empty = new Label("The threads of a design show here, in sewing order.");

    ThreadStripArea(DesignViewModel designs) {
        getStyleClass().add("thread-strip");
        chips.setOrientation(Orientation.HORIZONTAL);
        chips.setCellFactory(_ -> new Chip());
        chips.setAccessibleText("Threads in sewing order");
        chips.setPlaceholder(new Label());
        selection = new BlockList<>(chips, designs);
        empty.getStyleClass().add("hint");
        empty.setMouseTransparent(true);
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        getChildren().addAll(chips, empty);
        designs.planProperty().addListener((_, _, plan) -> show(plan));
        show(designs.planProperty().get());
    }

    static String threadName(ThreadColor thread) {
        return DesignFactsViewModel.threadName(thread);
    }

    private void show(StitchPlan plan) {
        List<StitchBlock> blocks = plan == null ? List.of() : plan.blocks();
        empty.setVisible(blocks.isEmpty());
        selection.show(blocks);
    }

    private static final class Chip extends ListCell<StitchBlock> {
        private final Rectangle swatch = new Rectangle(22, 34);
        private final Label name = new Label();
        private final Label stitches = new Label();
        private final HBox box;

        private Chip() {
            swatch.getStyleClass().add("swatch");
            swatch.setArcWidth(6);
            swatch.setArcHeight(6);
            stitches.getStyleClass().add("chip-detail");
            VBox text = new VBox(name, stitches);
            text.setMinWidth(0);
            box = new HBox(8, swatch, text);
            box.getStyleClass().add("chip");
            setPrefWidth(CHIP_WIDTH);
        }

        @Override
        protected void updateItem(StitchBlock block, boolean isEmpty) {
            super.updateItem(block, isEmpty);
            if (isEmpty || block == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            String thread = threadName(block.thread());
            String count = DesignFactsViewModel.stitches(block.stitchCount());
            swatch.setFill(Color.rgb(block.thread().red(), block.thread().green(), block.thread().blue()));
            name.setText((getIndex() + 1) + ". " + thread);
            stitches.setText(count);
            setGraphic(box);
            setAccessibleText("Block " + (getIndex() + 1) + " of " + getListView().getItems().size() + ", " + thread
                    + ", " + count);
        }
    }
}
