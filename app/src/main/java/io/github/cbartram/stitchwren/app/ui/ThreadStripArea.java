// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import java.util.Locale;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

/**
 * The strip along the bottom, with one chip for each block in sewing order. The arrow keys, Home and End move the
 * selection, and Escape removes it.
 */
final class ThreadStripArea extends StackPane {
    private static final double CHIP_WIDTH = 168;
    private static final double HEIGHT = 76;

    private final DesignViewModel designs;
    private final ListView<StitchBlock> chips = new ListView<>();
    private final Label empty = new Label("The threads of a design show here, in sewing order.");
    private boolean updating;

    ThreadStripArea(DesignViewModel designs) {
        this.designs = designs;
        getStyleClass().add("thread-strip");
        chips.setOrientation(Orientation.HORIZONTAL);
        chips.setCellFactory(_ -> new Chip());
        chips.setAccessibleText("Threads in sewing order");
        chips.setPlaceholder(new Label());
        empty.getStyleClass().add("hint");
        empty.setMouseTransparent(true);
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        getChildren().addAll(chips, empty);
        chips.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        chips.getSelectionModel().selectedIndexProperty().addListener((_, _, index) -> {
            if (!updating) {
                designs.select(index.intValue());
            }
        });
        designs.planProperty().addListener((_, _, plan) -> show(plan));
        designs.selectedBlockProperty().addListener(_ -> showSelection());
        show(designs.planProperty().get());
    }

    static String threadName(ThreadColor thread) {
        return thread.name().isBlank() ? thread.hex() : thread.name();
    }

    private void show(StitchPlan plan) {
        List<StitchBlock> blocks = plan == null ? List.of() : plan.blocks();
        updating = true;
        chips.getItems().setAll(blocks);
        updating = false;
        empty.setVisible(blocks.isEmpty());
        if (designs.selectedBlockProperty().get() == DesignViewModel.NO_BLOCK) {
            chips.scrollTo(0);
        }
        showSelection();
    }

    private void showSelection() {
        int selected = designs.selectedBlockProperty().get();
        updating = true;
        if (selected == DesignViewModel.NO_BLOCK) {
            chips.getSelectionModel().clearSelection();
        } else if (selected < chips.getItems().size()) {
            // A click has selected the chip already, and the list is still telling its listeners about it.
            if (chips.getSelectionModel().getSelectedIndex() != selected) {
                chips.getSelectionModel().clearAndSelect(selected);
            }
            chips.getFocusModel().focus(selected);
            if (!inView(selected)) {
                chips.scrollTo(selected);
            }
        }
        updating = false;
    }

    private boolean inView(int index) {
        return chips.lookupAll(".list-cell").stream()
                .filter(node -> node instanceof ListCell<?> cell && cell.getIndex() == index && cell.isVisible())
                .anyMatch(node -> node.getBoundsInParent().getMinX() >= 0
                        && node.getBoundsInParent().getMaxX() <= chips.getWidth());
    }

    private void onKey(KeyEvent event) {
        if (event.isShortcutDown() || event.isAltDown()) {
            return;
        }
        KeyCode key = event.getCode();
        if (key == KeyCode.LEFT || key == KeyCode.UP) {
            designs.moveSelection(-1);
        } else if (key == KeyCode.RIGHT || key == KeyCode.DOWN) {
            designs.moveSelection(1);
        } else if (key == KeyCode.HOME) {
            designs.select(0);
        } else if (key == KeyCode.END) {
            designs.select(chips.getItems().size() - 1);
        } else if (key == KeyCode.ESCAPE) {
            designs.select(DesignViewModel.NO_BLOCK);
        } else {
            return;
        }
        event.consume();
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
            String count = String.format(Locale.ROOT, "%,d stitches", block.stitchCount());
            swatch.setFill(Color.rgb(block.thread().red(), block.thread().green(), block.thread().blue()));
            name.setText((getIndex() + 1) + ". " + thread);
            stitches.setText(count);
            setGraphic(box);
            setAccessibleText("Block " + (getIndex() + 1) + " of " + getListView().getItems().size() + ", " + thread
                    + ", " + count);
        }
    }
}
