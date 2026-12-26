// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.engine.validate.Fixes;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The buttons that apply a fix and take it back. A fix says what it will do before it is applied.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class FixViews {
    /**
     * The button below a finding, when it has a fix.
     *
     * @param checked the plan that the finding was found in, or null while a check runs
     */
    static Optional<Node> button(Finding finding, Supplier<StitchPlan> checked, DesignViewModel designs,
                                 Executor background) {
        return finding.fix().map(fix -> {
            Button button = new Button(fix.label() + "…");
            button.setAccessibleText(fix.label() + ". Shows what will change before anything changes.");
            button.setOnAction(_ -> preview(button, finding, fix, checked.get(), designs, background));
            return button;
        });
    }

    /** Takes back the last fix. It takes no room while there is none. */
    static Button undo(DesignViewModel designs) {
        Button undo = new Button();
        undo.setWrapText(true);
        undo.setOnAction(_ -> designs.undoFix());
        designs.fixedProperty().addListener((_, _, next) -> label(undo, next));
        label(undo, designs.fixedProperty().get());
        return undo;
    }

    private static void label(Button undo, List<String> fixed) {
        undo.setVisible(!fixed.isEmpty());
        undo.setManaged(!fixed.isEmpty());
        undo.setText(fixed.isEmpty() ? "" : "Undo \"" + fixed.getLast() + "\"");
    }

    private static void preview(Button button, Finding finding, Fix fix, StitchPlan plan, DesignViewModel designs,
                                Executor background) {
        if (plan == null) {
            return;
        }
        button.setDisable(true);
        background.execute(() -> {
            String outcome = Fixes.outcome(finding.code(), plan, fix.apply(plan));
            Platform.runLater(() -> {
                button.setDisable(false);
                if (button.getScene() != null && confirmed(button, fix, outcome)) {
                    designs.applyFix(finding, plan);
                }
            });
        });
    }

    private static boolean confirmed(Button button, Fix fix, String outcome) {
        ButtonType apply = new ButtonType(fix.label(), ButtonBar.ButtonData.OK_DONE);
        Alert question = new Alert(Alert.AlertType.CONFIRMATION,
                outcome + "\n\nThe file you opened stays as it is, and you can undo this.",
                apply, ButtonType.CANCEL);
        question.initOwner(button.getScene().getWindow());
        question.setTitle(fix.label());
        question.setHeaderText("This is what will change");
        question.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        return question.showAndWait().filter(apply::equals).isPresent();
    }
}
