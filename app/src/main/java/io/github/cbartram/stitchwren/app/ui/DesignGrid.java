// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.library.DesignFile;
import io.github.cbartram.stitchwren.app.library.ThumbnailLoader;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.beans.value.ObservableBooleanValue;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Window;

/**
 * The cards in columns. It is a list of rows, so only the rows in view exist. The arrow keys move the selection, and
 * Enter or a double click opens it. Shift and Enter adds it to what is open.
 */
final class DesignGrid extends ListView<Integer> {
    private static final double TILE_WIDTH = 80;
    /** The border of the list and its scroll bar. */
    private static final double EDGES = 18;

    private final ThumbnailLoader thumbnails;
    private final Consumer<Path> open;
    private final List<Row> rows = new ArrayList<>();
    private List<DesignFile> designs = List.of();
    private Consumer<Path> add = _ -> { };
    private boolean canAdd;
    /** Held here, because what it is made from only holds it weakly. */
    private ObservableBooleanValue adding;
    private Path selected;
    private int columns = 1;

    DesignGrid(ThumbnailLoader thumbnails, Consumer<Path> open) {
        this.thumbnails = thumbnails;
        this.open = open;
        getStyleClass().add("design-grid");
        setAccessibleText("Designs");
        setCellFactory(_ -> new Row());
        setFixedCellSize(DesignTile.HEIGHT + 4);
        widthProperty().addListener(_ -> layoutColumns());
        addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        focusedProperty().addListener((_, _, focused) -> {
            if (focused && index() < 0 && !designs.isEmpty()) {
                select(0);
            }
        });
    }

    void onAdd(Consumer<Path> action, ObservableBooleanValue possible) {
        add = action;
        adding = possible;
        adding.addListener((_, _, now) -> {
            canAdd = now;
            rows.forEach(row -> row.tiles.forEach(tile -> tile.offerAdding(now)));
        });
        canAdd = possible.getValue();
        rows.forEach(row -> row.tiles.forEach(tile -> tile.offerAdding(canAdd)));
    }

    void show(List<DesignFile> next) {
        designs = next;
        fill();
    }

    /** Draws everything again, for example on a screen with another scale. */
    void redraw() {
        refresh();
    }

    /** Looks again at the files that couldn't be shown for now. */
    void retry() {
        rows.forEach(row -> row.tiles.forEach(DesignTile::retry));
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        if (attribute == AccessibleAttribute.FOCUS_ITEM) {
            for (Row row : rows) {
                for (DesignTile tile : row.tiles) {
                    if (tile.isVisible() && tile.design() != null && tile.design().file().equals(selected)) {
                        return tile;
                    }
                }
            }
        }
        return super.queryAccessibleAttribute(attribute, parameters);
    }

    private void layoutColumns() {
        int next = Math.max(1, (int) ((getWidth() - EDGES) / TILE_WIDTH));
        if (next != columns) {
            columns = next;
            fill();
            int index = index();
            if (index >= 0) {
                scrollTo(index / columns);
            }
        }
    }

    private void fill() {
        List<Integer> wanted = IntStream.range(0, Math.ceilDiv(designs.size(), columns)).boxed().toList();
        if (!getItems().equals(wanted)) {
            getItems().setAll(wanted);
        }
        refresh();
    }

    private int index() {
        for (int i = 0; selected != null && i < designs.size(); i++) {
            if (designs.get(i).file().equals(selected)) {
                return i;
            }
        }
        return -1;
    }

    private void select(int index) {
        selected = designs.get(index).file();
        rows.forEach(Row::mark);
        // After the row has been scrolled into view and has its cards.
        Platform.runLater(() -> notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM));
    }

    /** Scrolls only when the row isn't already in view. */
    private void reveal(int row) {
        double top = localToScene(getBoundsInLocal()).getMinY();
        double bottom = localToScene(getBoundsInLocal()).getMaxY();
        for (Row cell : rows) {
            if (cell.isVisible() && cell.getItem() != null && cell.getItem() == row) {
                var bounds = cell.localToScene(cell.getBoundsInLocal());
                if (bounds.getMinY() >= top - 1 && bounds.getMaxY() <= bottom + 1) {
                    return;
                }
                if (bounds.getMinY() < top) {
                    scrollTo(row);
                    return;
                }
            }
        }
        scrollTo(Math.max(0, row - rowsInView() + 1));
    }

    private int rowsInView() {
        return Math.max(1, (int) (getHeight() / getFixedCellSize()));
    }

    private void key(KeyEvent event) {
        if (designs.isEmpty() || event.isShortcutDown() || event.isAltDown()) {
            return;
        }
        int from = index();
        int to;
        switch (event.getCode()) {
            case ENTER -> {
                if (from >= 0 && !event.isShiftDown()) {
                    open.accept(selected);
                } else if (from >= 0 && canAdd && !ProjectFiles.isProject(designs.get(from).name())) {
                    add.accept(selected);
                }
                event.consume();
                return;
            }
            case LEFT -> to = from - 1;
            case RIGHT -> to = from + 1;
            case UP -> to = from - columns >= 0 ? from - columns : from;
            case DOWN -> to = from + columns < designs.size() ? from + columns : designs.size() - 1;
            case PAGE_UP -> to = from - columns * rowsInView();
            case PAGE_DOWN -> to = from + columns * rowsInView();
            case HOME -> to = 0;
            case END -> to = designs.size() - 1;
            default -> {
                return;
            }
        }
        to = from < 0 ? 0 : Math.clamp(to, 0, designs.size() - 1);
        select(to);
        reveal(to / columns);
        event.consume();
    }

    private final class Row extends ListCell<Integer> {
        private final List<DesignTile> tiles = new ArrayList<>();
        private final HBox box = new HBox();

        private Row() {
            rows.add(this);
            // The list is never wider than its view.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(Integer row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                tiles.forEach(tile -> tile.show(null, 0));
                setGraphic(null);
                return;
            }
            while (tiles.size() < columns) {
                DesignTile tile = new DesignTile(thumbnails, file -> add.accept(file));
                tile.offerAdding(canAdd);
                tile.setOnMouseClicked(event -> {
                    if (event.getButton() == MouseButton.PRIMARY && tile.design() != null) {
                        DesignGrid.this.requestFocus();
                        selected = tile.design().file();
                        rows.forEach(Row::mark);
                        if (event.getClickCount() == 2) {
                            open.accept(selected);
                        }
                    }
                });
                HBox.setHgrow(tile, Priority.ALWAYS);
                tile.setMaxWidth(Double.MAX_VALUE);
                tile.setPrefWidth(0);
                tiles.add(tile);
            }
            while (tiles.size() > columns) {
                tiles.removeLast().show(null, 0);
            }
            Window window = getScene() == null ? null : getScene().getWindow();
            int across = (int) Math.round(DesignTile.PICTURE * (window == null ? 1 : window.getOutputScaleX()));
            for (int column = 0; column < tiles.size(); column++) {
                int index = row * columns + column;
                tiles.get(column).show(index < designs.size() ? designs.get(index) : null, across);
            }
            box.getChildren().setAll(tiles);
            setGraphic(box);
            mark();
        }

        private void mark() {
            tiles.forEach(tile -> tile.select(tile.design() != null && tile.design().file().equals(selected)));
        }
    }
}
