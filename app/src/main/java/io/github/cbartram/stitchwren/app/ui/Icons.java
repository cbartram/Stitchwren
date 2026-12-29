// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Our own small drawings for buttons, each in a square of 16 units. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Icons {
    static final String LEFT = "M1 1H2.5V15H1ZM4 3H14V6.5H4ZM4 9.5H10V13H4Z";
    static final String MIDDLE_ACROSS = "M7.25 1H8.75V3H13V6.5H8.75V9.5H11V13H8.75V15H7.25V13H5V9.5H7.25V6.5H3V3H7.25Z";
    static final String RIGHT = "M13.5 1H15V15H13.5ZM2 3H12V6.5H2ZM6 9.5H12V13H6Z";
    static final String TOP = "M1 1H15V2.5H1ZM3 4H6.5V14H3ZM9.5 4H13V10H9.5Z";
    static final String MIDDLE_DOWN = "M1 7.25H3V3H6.5V7.25H9.5V5H13V7.25H15V8.75H13V11H9.5V8.75H6.5V13H3V8.75H1Z";
    static final String BOTTOM = "M1 13.5H15V15H1ZM3 2H6.5V12H3ZM9.5 6H13V12H9.5Z";
    static final String SPACE_ACROSS = "M1 1H2.5V15H1ZM13.5 1H15V15H13.5ZM6 4H10V12H6Z";
    static final String SPACE_DOWN = "M1 1H15V2.5H1ZM1 13.5H15V15H1ZM4 6H12V10H4Z";
    /** A line in the middle, a full shape on one side of it and its outline on the other. */
    static final String MIRROR_ACROSS = "M7.4 1H8.6V15H7.4ZM6 3V13H1ZM10 3L15 13H10ZM11 7.2V12H13.4Z";
    static final String MIRROR_DOWN = "M1 7.4H15V8.6H1ZM3 6H13V1ZM3 10L13 15V10ZM7.2 11H12V13.4Z";
    static final String CROSS = "M3.5 2.4L8 6.9L12.5 2.4L13.6 3.5L9.1 8L13.6 12.5L12.5 13.6L8 9.1L3.5 13.6"
            + "L2.4 12.5L6.9 8L2.4 3.5Z";
    static final String PLUS = "M6.5 2H9.5V6.5H14V9.5H9.5V14H6.5V9.5H2V6.5H6.5Z";
    static final String GRIP = "M4 2H7V5H4ZM9 2H12V5H9ZM4 6.5H7V9.5H4ZM9 6.5H12V9.5H9ZM4 11H7V14H4ZM9 11H12V14H9Z";

    static Node of(String drawing) {
        SVGPath path = new SVGPath();
        path.setContent(drawing);
        path.setFillRule(javafx.scene.shape.FillRule.EVEN_ODD);
        path.getStyleClass().add("drawn");
        // The square around it keeps the drawings the same size, however far they reach.
        Rectangle square = new Rectangle(16, 16);
        square.setFill(javafx.scene.paint.Color.TRANSPARENT);
        return new Group(square, path);
    }
}
