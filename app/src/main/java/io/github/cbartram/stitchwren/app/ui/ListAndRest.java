// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;

/**
 * The content of the one scroll pane of the tab "Designs": a line that says that there is nothing, the list, and what
 * is below it. While the list, at two rows or more, and the rest fit into the pane together, the list takes what is
 * left and scrolls by itself. In a shorter pane the list shows all its rows, and only the pane scrolls.
 */
final class ListAndRest extends Region {
    /** The border above and below the rows. */
    static final double BORDER = 4;

    private final ScrollPane pane;
    private final Region none;
    private final DesignList list;
    private final Region rest;

    ListAndRest(ScrollPane pane, Region none, DesignList list, Region rest) {
        this.pane = pane;
        this.none = none;
        this.list = list;
        this.rest = rest;
        getChildren().addAll(none, list, rest);
        pane.viewportBoundsProperty().addListener((_, before, now) -> {
            if (before.getHeight() != now.getHeight()) {
                requestLayout();
            }
        });
        // The skin of a scroll pane keeps a change of its content to itself, so the pane asks for its new height here.
        needsLayoutProperty().addListener((_, _, needed) -> {
            if (needed) {
                pane.requestLayout();
            }
        });
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
        double across = width < 0 ? getWidth() : width;
        return tall(none, across) + listHeight(across) + tall(rest, across);
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double y = 0;
        double[] heights = {tall(none, width), listHeight(width), tall(rest, width)};
        Node[] parts = {none, list, rest};
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isManaged()) {
                ((Region) parts[i]).resizeRelocate(0, y, width, heights[i]);
                y += heights[i];
            }
        }
    }

    private double tall(Region part, double width) {
        return part.isManaged() ? snapSizeY(part.prefHeight(width)) : 0;
    }

    private double listHeight(double width) {
        int rows = list.getItems().size();
        if (!list.isManaged() || rows == 0) {
            return 0;
        }
        double all = rows * DesignList.ROW + BORDER;
        double room = Math.floor(pane.getViewportBounds().getHeight() - tall(rest, width));
        return room >= Math.min(2, rows) * DesignList.ROW + BORDER ? Math.min(all, room) : all;
    }
}
