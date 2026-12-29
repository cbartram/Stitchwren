// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Side;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

/**
 * A side area with an edge that changes its width, by dragging or with the arrow keys. It can be hidden.
 */
final class SidePanel extends HBox {
    static final double MIN_WIDTH = 160;
    static final double MAX_WIDTH = 480;
    /** What stays free for the middle of a narrow window. */
    private static final double MIDDLE = 240;
    private static final double KEY_STEP = 16;

    private final DoubleProperty wanted = new SimpleDoubleProperty();
    private final BooleanProperty shown = new SimpleBooleanProperty();
    private double pressedAt;
    private double pressedWidth;

    /**
     * @param side        {@link Side#LEFT} or {@link Side#RIGHT}
     * @param windowWidth keeps the panel from squeezing the middle out of a narrow window
     */
    SidePanel(Side side, String name, Region content, double width, boolean isShown,
              ReadOnlyDoubleProperty windowWidth) {
        int direction = side == Side.LEFT ? 1 : -1;
        Region edge = new Region();
        edge.getStyleClass().add("edge");
        edge.setMinWidth(6);
        edge.setPrefWidth(6);
        edge.setCursor(Cursor.H_RESIZE);
        edge.setFocusTraversable(true);
        edge.setAccessibleRole(AccessibleRole.SLIDER);
        edge.setAccessibleText("Width of the " + name + ". Change it with the left and right arrow keys.");
        edge.setOnMousePressed(event -> {
            pressedAt = event.getScreenX();
            pressedWidth = getWidth() - edge.getWidth();
        });
        edge.setOnMouseDragged(event -> setWanted(pressedWidth + direction * (event.getScreenX() - pressedAt)));
        edge.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.LEFT || event.getCode() == KeyCode.RIGHT) {
                int key = event.getCode() == KeyCode.RIGHT ? 1 : -1;
                setWanted(getWidth() - edge.getWidth() + direction * key * KEY_STEP);
                event.consume();
            }
        });

        // Nothing of a panel is ever painted over what lies below it.
        Rectangle within = new Rectangle();
        within.widthProperty().bind(widthProperty());
        within.heightProperty().bind(heightProperty());
        setClip(within);
        content.setMinWidth(0);
        content.setMinHeight(0);
        setMinHeight(0);
        content.prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> Math.min(wanted.get(), Math.max(MIN_WIDTH, (windowWidth.get() - MIDDLE) / 2)),
                wanted, windowWidth));
        content.maxWidthProperty().bind(content.prefWidthProperty());
        HBox.setHgrow(content, Priority.NEVER);
        if (side == Side.LEFT) {
            getChildren().addAll(content, edge);
        } else {
            getChildren().addAll(edge, content);
        }
        setWanted(width);
        shown.set(isShown);
        visibleProperty().bind(shown);
        managedProperty().bind(shown);
    }

    private void setWanted(double width) {
        wanted.set(Math.clamp(width, MIN_WIDTH, MAX_WIDTH));
    }

    /** The width that was chosen, which a narrow window may not have room for. */
    double wantedWidth() {
        return wanted.get();
    }

    BooleanProperty shownProperty() {
        return shown;
    }
}
