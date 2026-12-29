// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Sets up a scroll pane that fits its width and can be scrolled without a mouse.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class ScrollAreas {
    /** A scroll pane can't get the focus by itself. With it, the arrow and page keys scroll. */
    static void keyboard(ScrollPane pane, String accessibleName) {
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.setFocusTraversable(true);
        pane.setAccessibleText(accessibleName);
        pane.getStyleClass().add("keyboard-scroll");
    }

    /** Brings whatever inside the pane gets the focus into view. */
    static void followFocus(ScrollPane pane) {
        pane.sceneProperty().addListener((_, _, scene) -> {
            if (scene != null) {
                scene.focusOwnerProperty().addListener((_, _, focused) -> {
                    if (focused != null && isInside(focused, pane.getContent())) {
                        // Later, because what has just appeared or changed isn't laid out yet.
                        Platform.runLater(() -> reveal(pane, focused));
                    }
                });
            }
        });
    }

    /**
     * The area as it is while there is room for all of it. When there isn't, it scrolls, so that none of it covers
     * what is below. It asks for as much height as its content has at its width.
     */
    static ScrollPane whenShort(Region content) {
        // A scroll pane asks for the height of its content without a width, which counts every wrapped text as a line.
        ScrollPane pane = new ScrollPane(content) {
            @Override
            public Orientation getContentBias() {
                return Orientation.HORIZONTAL;
            }

            @Override
            protected double computePrefHeight(double width) {
                double inner = width < 0 ? -1 : width - snappedLeftInset() - snappedRightInset();
                return snappedTopInset() + content.prefHeight(inner) + snappedBottomInset();
            }
        };
        // The skin of a scroll pane keeps a change of its content to itself, so the pane asks for its new height here.
        content.needsLayoutProperty().addListener((_, _, needed) -> {
            if (needed) {
                pane.requestLayout();
            }
        });
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.setFocusTraversable(false);
        pane.getStyleClass().add("when-short");
        followFocus(pane);
        return pane;
    }

    /**
     * Scrolls as little as needed to have the node in sight. A node that is taller than the pane fills the pane with a
     * part of itself.
     */
    static void reveal(ScrollPane pane, Node node) {
        pane.layout();
        Node content = pane.getContent();
        double viewport = pane.getViewportBounds().getHeight();
        double range = content.getLayoutBounds().getHeight() - viewport;
        if (viewport <= 0 || range <= 0) {
            return;
        }
        Bounds shown = content.sceneToLocal(node.localToScene(node.getBoundsInLocal()));
        reveal(pane, shown.getMinY(), shown.getMaxY());
    }

    /** Scrolls as little as needed to have this stretch of the content in sight. */
    static void reveal(ScrollPane pane, double from, double to) {
        pane.layout();
        double viewport = pane.getViewportBounds().getHeight();
        double range = pane.getContent().getLayoutBounds().getHeight() - viewport;
        if (viewport <= 0 || range <= 0) {
            return;
        }
        double top = pane.getVvalue() * range;
        double wanted = Math.clamp(top, Math.min(from, to - viewport), Math.max(from, to - viewport));
        if (wanted != top) {
            pane.setVvalue(Math.clamp(wanted / range, 0, 1));
        }
    }

    private static boolean isInside(Node node, Node container) {
        for (Node parent = node; parent != null; parent = parent.getParent()) {
            if (parent == container) {
                return true;
            }
        }
        return false;
    }
}
