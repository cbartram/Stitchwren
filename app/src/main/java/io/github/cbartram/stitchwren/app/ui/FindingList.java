// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;

/**
 * Findings one below the other. Errors, warnings and hints each have a shape and a word of their own besides their
 * color. A finding can have a control below its message, such as a button that applies its fix.
 */
final class FindingList extends VBox {
    private final Function<Finding, Optional<Node>> action;

    /** @param action the control below a finding, if it gets one */
    FindingList(Function<Finding, Optional<Node>> action) {
        this.action = action;
        getStyleClass().add("findings");
        getStylesheets().add(FindingList.class.getResource("findings.css").toExternalForm());
    }

    void show(List<Finding> findings) {
        getChildren().setAll(findings.stream().map(this::row).toList());
    }

    private Node row(Finding finding) {
        String kind = kind(finding.severity());
        Label word = new Label(kind);
        word.getStyleClass().add("finding-kind");
        Label message = new Label(finding.message());
        message.setWrapText(true);
        message.setMinHeight(USE_PREF_SIZE);
        message.setAccessibleText(kind + ": " + finding.message());
        VBox text = new VBox(2, word, message);
        text.setMinWidth(0);
        action.apply(finding).ifPresent(text.getChildren()::add);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(8, symbol(finding.severity()), text);
        row.getStyleClass().addAll("finding", kind.toLowerCase(java.util.Locale.ROOT));
        return row;
    }

    private static String kind(Severity severity) {
        return switch (severity) {
            case ERROR -> "Error";
            case WARNING -> "Warning";
            case FIXED -> "Hint";
        };
    }

    /** An eight cornered sign for an error, a triangle for a warning and a circle for a hint. */
    private static SVGPath symbol(Severity severity) {
        SVGPath symbol = new SVGPath();
        symbol.setContent(switch (severity) {
            case ERROR -> "M5 0H11L16 5V11L11 16H5L0 11V5Z"
                    + "M5.2 4L8 6.8L10.8 4L12 5.2L9.2 8L12 10.8L10.8 12L8 9.2L5.2 12L4 10.8L6.8 8L4 5.2Z";
            case WARNING -> "M8 1L16 15H0ZM7 6H9V10.5H7ZM7 12H9V14H7Z";
            case FIXED -> "M0 8A8 8 0 1 1 16 8A8 8 0 1 1 0 8ZM7 3.5H9V5.5H7ZM7 7H9V12.5H7Z";
        });
        symbol.setFillRule(FillRule.EVEN_ODD);
        symbol.getStyleClass().add("finding-symbol");
        return symbol;
    }
}
