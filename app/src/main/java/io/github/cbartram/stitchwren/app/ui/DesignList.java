// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * The designs in sewing order. What is picked here is what is picked on the hoop. The order changes by dragging, and
 * with Alt and the up and down keys, and Delete takes the picked designs out.
 */
final class DesignList extends ListView<ObjectId> {
    static final double ROW = 52;
    private static final DataFormat FORMAT = new DataFormat("application/x-stitchwren-design-order");
    private static final PseudoClass BEFORE = PseudoClass.getPseudoClass("before");
    private static final PseudoClass AFTER = PseudoClass.getPseudoClass("after");

    private final ArrangeViewModel arrange;
    private final DesignViewModel designs;
    private final DesignPictures pictures;
    private List<ArrangeViewModel.Row> rows = List.of();
    /** Whether the selection is being set from what is picked, and isn't a choice of the person. */
    private boolean showing;
    /** Whether the person's choice is being handed on, so the selection must not be touched. */
    private boolean choosing;

    DesignList(ArrangeViewModel arrange, DesignViewModel designs, Executor background) {
        this.arrange = arrange;
        this.designs = designs;
        pictures = new DesignPictures(background, this::refresh);
        getStyleClass().add("design-list");
        setAccessibleText("Designs in sewing order. Alt with up or down changes the order, Delete takes out.");
        setFixedCellSize(ROW);
        setCellFactory(_ -> new Entry());
        getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        getSelectionModel().getSelectedItems().addListener((ListChangeListener<ObjectId>) _ -> {
            if (!showing) {
                choosing = true;
                designs.pickDesigns(getSelectionModel().getSelectedItems().stream()
                        .filter(java.util.Objects::nonNull).toList());
                choosing = false;
            }
        });
        addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        setOnDragOver(event -> {
            if (event.getDragboard().hasContent(FORMAT)) {
                event.acceptTransferModes(TransferMode.MOVE);
                event.consume();
            }
        });
        setOnDragDropped(event -> drop(event, getItems().size()));
    }

    void show(List<ArrangeViewModel.Row> next, Set<ObjectId> picked) {
        showing = true;
        List<ObjectId> ids = next.stream().map(ArrangeViewModel.Row::id).toList();
        boolean sameRows = next.equals(rows);
        rows = next;
        if (!getItems().equals(ids)) {
            getItems().setAll(ids);
        } else if (!sameRows) {
            refresh();
        }
        if (!choosing) {
            select(picked);
        }
        showing = false;
    }

    private void select(Set<ObjectId> picked) {
        var selection = getSelectionModel();
        if (new LinkedHashSet<>(selection.getSelectedItems()).equals(picked)) {
            return;
        }
        selection.clearSelection();
        int first = -1;
        for (int i = 0; i < getItems().size(); i++) {
            if (picked.contains(getItems().get(i))) {
                selection.select(i);
                first = first < 0 ? i : first;
            }
        }
        if (first >= 0) {
            getFocusModel().focus(first);
            scrollIntoView(first);
        }
    }

    /** Scrolls only when the row isn't in view. */
    private void scrollIntoView(int index) {
        boolean seen = lookupAll(".list-cell").stream().anyMatch(node -> node instanceof ListCell<?> cell
                && cell.getIndex() == index && cell.isVisible()
                && cell.getBoundsInParent().getMinY() >= -1
                && cell.getBoundsInParent().getMaxY() <= getHeight() + 1);
        if (!seen) {
            scrollTo(index);
        }
    }

    private void key(KeyEvent event) {
        if (event.isAltDown() && (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN)) {
            arrange.run(event.getCode() == KeyCode.UP
                    ? ArrangeViewModel.Action.EARLIER : ArrangeViewModel.Action.LATER);
        } else if (event.getCode() == KeyCode.DELETE || event.getCode() == KeyCode.BACK_SPACE) {
            arrange.run(ArrangeViewModel.Action.TAKE_OUT);
        } else {
            return;
        }
        event.consume();
    }

    private void drop(DragEvent event, int before) {
        Dragboard dragboard = event.getDragboard();
        if (!dragboard.hasContent(FORMAT)) {
            return;
        }
        int from = (Integer) dragboard.getContent(FORMAT);
        if (from >= 0 && from < getItems().size()) {
            ObjectId dragged = getItems().get(from);
            Set<ObjectId> picked = designs.pickedDesignsProperty().get();
            arrange.moveTo(picked.contains(dragged) ? picked : Set.of(dragged), before);
            event.setDropCompleted(true);
        }
        event.consume();
    }

    private final class Entry extends ListCell<ObjectId> {
        private final ImageView picture = new ImageView();
        private final Label name = new Label();
        private final Label size = new Label();
        private final Button remove = new Button();
        private final HBox box;

        private Entry() {
            picture.setFitWidth(40);
            picture.setFitHeight(40);
            picture.setPreserveRatio(true);
            StackPane frame = new StackPane(picture);
            frame.setMinSize(40, 40);
            frame.setMaxSize(40, 40);
            size.getStyleClass().add("hint");
            VBox words = new VBox(name, size);
            words.setAlignment(Pos.CENTER_LEFT);
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            remove.setGraphic(Icons.of(Icons.CROSS));
            remove.getStyleClass().add("remove");
            // Delete does the same with the keyboard.
            remove.setFocusTraversable(false);
            remove.setOnAction(_ -> arrange.takeOut(Set.of(getItem())));
            remove.setOnMouseClicked(javafx.event.Event::consume);
            box = new HBox(8, Icons.of(Icons.GRIP), frame, words, remove);
            box.getStyleClass().add("design-row");
            box.setAlignment(Pos.CENTER_LEFT);
            // The list is never wider than its view.
            setPrefWidth(0);
            setOnDragDetected(event -> {
                if (!isEmpty()) {
                    ClipboardContent content = new ClipboardContent();
                    content.put(FORMAT, getIndex());
                    startDragAndDrop(TransferMode.MOVE).setContent(content);
                    event.consume();
                }
            });
            setOnDragOver(event -> {
                if (event.getDragboard().hasContent(FORMAT)) {
                    event.acceptTransferModes(TransferMode.MOVE);
                    boolean after = isEmpty() || event.getY() > getHeight() / 2;
                    pseudoClassStateChanged(BEFORE, !isEmpty() && !after);
                    pseudoClassStateChanged(AFTER, !isEmpty() && after);
                    event.consume();
                }
            });
            setOnDragExited(_ -> {
                pseudoClassStateChanged(BEFORE, false);
                pseudoClassStateChanged(AFTER, false);
            });
            setOnDragDropped(event -> drop(event, isEmpty() ? DesignList.this.getItems().size()
                    : getIndex() + (event.getY() > getHeight() / 2 ? 1 : 0)));
        }

        @Override
        protected void updateItem(ObjectId design, boolean empty) {
            super.updateItem(design, empty);
            ArrangeViewModel.Row row = empty ? null
                    : rows.stream().filter(one -> one.id().equals(design)).findFirst().orElse(null);
            if (row == null) {
                setGraphic(null);
                setTooltip(null);
                setAccessibleText(null);
                return;
            }
            name.setText(row.number() + ". " + row.name());
            size.setText(row.size());
            designs.documentProperty().get().object(design).ifPresent(object ->
                    picture.setImage(pictures.of(designs.documentProperty().get(), object)));
            remove.setAccessibleText("Take out " + row.name());
            remove.setTooltip(new Tooltip("Take out " + row.name()));
            setTooltip(new Tooltip(row.name()));
            setAccessibleText(row.number() + ". " + row.name() + ", " + row.size());
            setGraphic(box);
        }
    }
}
