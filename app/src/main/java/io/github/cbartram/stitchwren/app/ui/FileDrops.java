// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.arrange.DropRule;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

/**
 * Files and cards of the library that are dragged over the window. While they are there, the window says in words what
 * letting go will do, and frames the hoop when that is adding. See {@link DropRule}.
 */
final class FileDrops {
    static final DataFormat CARD = new DataFormat("application/x-stitchwren-library-card");
    private static final double MARGIN = 12;

    private final DesignViewModel designs;
    private final ArrangeViewModel arrange;
    private final Node hoop;
    private final Region frame = new Region();
    private final Label words = new Label();
    private final Pane overlay;

    FileDrops(DesignViewModel designs, ArrangeViewModel arrange, Node hoop) {
        this.designs = designs;
        this.arrange = arrange;
        this.hoop = hoop;
        frame.getStyleClass().add("drop-frame");
        words.getStyleClass().add("drop-words");
        words.setWrapText(true);
        overlay = new Pane(frame, words) {
            @Override
            protected void layoutChildren() {
                place();
            }
        };
        overlay.setMouseTransparent(true);
        overlay.setVisible(false);
    }

    /** Lies over the window, and takes no mouse. */
    Node overlay() {
        return overlay;
    }

    void accept(Scene scene) {
        scene.setOnDragOver(event -> {
            DropRule rule = rule(event);
            if (rule.kind() != DropRule.Kind.NOTHING) {
                event.acceptTransferModes(TransferMode.COPY);
            }
            show(rule);
            event.consume();
        });
        scene.setOnDragDropped(event -> {
            event.setDropCompleted(drop(rule(event)));
            overlay.setVisible(false);
            event.consume();
        });
        // Only the root hears this when the pointer leaves the window, and not when it moves about inside.
        scene.getRoot().setOnDragExited(_ -> overlay.setVisible(false));
    }

    private DropRule rule(DragEvent event) {
        Bounds area = hoop.localToScene(hoop.getBoundsInLocal());
        return DropRule.of(files(event.getDragboard()), designs.design().isPresent(),
                area.contains(event.getSceneX(), event.getSceneY()), event.getDragboard().hasContent(CARD));
    }

    private static List<Path> files(Dragboard dragboard) {
        if (dragboard.hasContent(CARD)) {
            return List.of(Path.of((String) dragboard.getContent(CARD)));
        }
        return dragboard.hasFiles() ? dragboard.getFiles().stream().map(File::toPath).toList() : List.of();
    }

    private boolean drop(DropRule rule) {
        NumberField.takeTyped(overlay.getScene());
        switch (rule.kind()) {
            case OPEN -> designs.open(rule.files());
            case ADD -> designs.add(rule.files(), arrange.placement());
            case NOTHING -> {
                return false;
            }
        }
        return true;
    }

    /** Says what a drop would do now. */
    void show(DropRule rule) {
        words.setText(rule.words());
        frame.setVisible(rule.kind() == DropRule.Kind.ADD);
        overlay.setVisible(!rule.words().isEmpty());
        overlay.requestLayout();
    }

    private void place() {
        Bounds area = overlay.sceneToLocal(hoop.localToScene(hoop.getBoundsInLocal()));
        frame.resizeRelocate(area.getMinX() + MARGIN / 2, area.getMinY() + MARGIN / 2,
                area.getWidth() - MARGIN, area.getHeight() - MARGIN);
        double width = Math.min(words.prefWidth(-1), Math.max(0, area.getWidth() - 2 * MARGIN));
        double height = words.prefHeight(width);
        words.resizeRelocate(area.getMinX() + (area.getWidth() - width) / 2, area.getMinY() + 2 * MARGIN,
                width, height);
    }
}
