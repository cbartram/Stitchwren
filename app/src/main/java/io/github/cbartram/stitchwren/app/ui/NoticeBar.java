// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.Problem;
import java.util.HashSet;
import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Messages above the window content: why a file didn't open, and what the reader of the open design lost or guessed.
 */
final class NoticeBar extends VBox {
    private static final double MAX_DETAIL_HEIGHT = 80;
    /** A window below this height shows two lines of each message, and the rest by scrolling. */
    private static final double SHORT_WINDOW = 600;
    private static final double SHORT_DETAIL_HEIGHT = 36;

    private final DesignViewModel designs;
    private final BooleanBinding shortWindow;
    private boolean warningsClosed;

    NoticeBar(DesignViewModel designs, ReadOnlyDoubleProperty windowHeight) {
        this.designs = designs;
        this.shortWindow = windowHeight.lessThan(SHORT_WINDOW);
        designs.problemProperty().addListener(_ -> update());
        // Another design, or one that was added with warnings of its own, shows them again.
        designs.designProperty().addListener(_ -> {
            warningsClosed = false;
            update();
        });
        designs.warningsProperty().addListener((_, before, after) -> {
            warningsClosed &= new HashSet<>(before).containsAll(after);
            update();
        });
        designs.nameProperty().addListener((_, _, _) -> update());
        update();
    }

    private void update() {
        getChildren().clear();
        Problem problem = designs.problemProperty().get();
        if (problem != null) {
            add("error", problem.title(), problem.detail(), designs::dismissProblem);
        }
        List<String> warnings = designs.warningsProperty().get();
        if (!warnings.isEmpty() && !warningsClosed) {
            add("warning", "Please check " + designs.name(), String.join("\n", warnings), () -> {
                warningsClosed = true;
                update();
            });
        }
        setVisible(!getChildren().isEmpty());
        setManaged(!getChildren().isEmpty());
    }

    private void add(String kind, String title, String detail, Runnable close) {
        Label heading = new Label(title);
        heading.getStyleClass().add("notice-title");
        // A long file name is cut off in a short window. The whole title is still read out.
        heading.wrapTextProperty().bind(shortWindow.not());
        heading.setAccessibleText(title);
        Label text = new Label(detail);
        text.setWrapText(true);
        // A design can come with hundreds of warnings, which must not push the rest of the window away.
        ScrollPane details = new ScrollPane(text);
        ScrollAreas.keyboard(details, "Message: " + title);
        details.maxHeightProperty().bind(Bindings.when(shortWindow)
                .then(SHORT_DETAIL_HEIGHT).otherwise(MAX_DETAIL_HEIGHT));
        details.getStyleClass().add("notice-details");
        VBox words = new VBox(heading, details);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        Button button = new Button("Close");
        button.setMinWidth(USE_PREF_SIZE);
        button.setAccessibleText("Close the message: " + title);
        button.setOnAction(_ -> close.run());
        HBox notice = new HBox(12, words, button);
        notice.getStyleClass().addAll("notice", kind);
        notice.setAccessibleText(title + ". " + detail);
        getChildren().add(notice);
    }
}
