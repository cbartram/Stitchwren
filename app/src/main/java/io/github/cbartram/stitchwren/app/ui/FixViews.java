// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.engine.validate.Fixes;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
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
import javafx.scene.layout.Region;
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
     * @param lengths the unit that the preview writes lengths in
     */
    static Optional<Node> button(Finding finding, Supplier<StitchPlan> checked, Supplier<LengthText> lengths,
                                 DesignViewModel designs, Executor background) {
        return finding.fix().map(fix -> {
            Button button = new Button(fix.label() + "…");
            button.setAccessibleText(fix.label() + ". Shows what will change before anything changes.");
            // A narrow window wraps the words instead of cutting them off.
            button.setWrapText(true);
            button.setMinHeight(Region.USE_PREF_SIZE);
            button.setOnAction(_ ->
                    preview(button, finding, fix, checked.get(), lengths.get(), designs, background));
            return button;
        });
    }

    /**
     * Undoes the step when it was the last fix, for where the menu is out of reach. It takes no room otherwise.
     */
    static Button undo(DesignViewModel designs) {
        Button undo = new Button();
        undo.setWrapText(true);
        undo.setOnAction(_ -> designs.undo());
        designs.fixedProperty().addListener(_ -> label(undo, designs));
        designs.undoNameProperty().addListener(_ -> label(undo, designs));
        label(undo, designs);
        return undo;
    }

    private static void label(Button undo, DesignViewModel designs) {
        String step = designs.undoNameProperty().get();
        List<String> fixed = designs.fixedProperty().get();
        boolean fix = !fixed.isEmpty() && DesignViewModel.stepName(fixed.getLast()).equals(step);
        undo.setVisible(fix);
        undo.setManaged(fix);
        undo.setText(fix ? "Undo " + step : "");
    }

    private static void preview(Button button, Finding finding, Fix fix, StitchPlan plan, LengthText lengths,
                                DesignViewModel designs, Executor background) {
        if (plan == null) {
            return;
        }
        boolean several = designs.documentProperty().get().objects().size() > 1;
        button.setDisable(true);
        background.execute(() -> {
            String outcome = Fixes.preview(finding.code(), plan, fix.apply(plan), lengths, several);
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
        question.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        return SystemDialogs.of(button.getScene().getWindow()).ask(question).filter(apply::equals).isPresent();
    }
}
