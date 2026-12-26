// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import java.util.List;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/**
 * Ties a list with one item for each block to the selected block, in both directions. The arrow keys, Home and End
 * move the selection, and Escape removes it.
 */
final class BlockList<T> {
    private final ListView<T> list;
    private final DesignViewModel designs;
    private boolean updating;

    BlockList(ListView<T> list, DesignViewModel designs) {
        this(list, designs, () -> { });
    }

    /** @param moved runs when another block gets selected, after the list has scrolled to it */
    BlockList(ListView<T> list, DesignViewModel designs, Runnable moved) {
        this.list = list;
        this.designs = designs;
        list.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        list.getSelectionModel().selectedIndexProperty().addListener((_, _, index) -> {
            if (!updating) {
                designs.select(index.intValue());
            }
        });
        designs.selectedBlockProperty().addListener(_ -> {
            showSelection();
            moved.run();
        });
    }

    void show(List<T> items) {
        updating = true;
        list.getItems().setAll(items);
        updating = false;
        if (designs.selectedBlockProperty().get() == DesignViewModel.NO_BLOCK) {
            list.scrollTo(0);
        }
        showSelection();
    }

    private void showSelection() {
        int selected = designs.selectedBlockProperty().get();
        updating = true;
        if (selected == DesignViewModel.NO_BLOCK) {
            list.getSelectionModel().clearSelection();
        } else if (selected < list.getItems().size()) {
            // A click has selected the item already, and the list is still telling its listeners about it.
            if (list.getSelectionModel().getSelectedIndex() != selected) {
                list.getSelectionModel().clearAndSelect(selected);
            }
            list.getFocusModel().focus(selected);
            if (!inView(selected)) {
                list.scrollTo(selected);
            }
        }
        updating = false;
    }

    private boolean inView(int index) {
        return list.lookupAll(".list-cell").stream()
                .filter(node -> node instanceof ListCell<?> cell && cell.getIndex() == index && cell.isVisible())
                .anyMatch(node -> node.getBoundsInParent().getMinX() >= 0
                        && node.getBoundsInParent().getMaxX() <= list.getWidth()
                        && node.getBoundsInParent().getMinY() >= 0
                        && node.getBoundsInParent().getMaxY() <= list.getHeight());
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
            designs.select(list.getItems().size() - 1);
        } else if (key == KeyCode.ESCAPE) {
            designs.select(DesignViewModel.NO_BLOCK);
        } else {
            return;
        }
        event.consume();
    }
}
