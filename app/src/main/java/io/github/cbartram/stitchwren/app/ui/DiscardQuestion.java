// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel.Unsaved;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.stage.Window;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Asks before unsaved changes are lost. Keeping them is what Enter, Escape and closing the question do.
 * The changes can also be saved as a project first.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class DiscardQuestion {
    /** @param save saves the project, and says whether that worked */
    static boolean ask(Window owner, Unsaved unsaved, BooleanSupplier save) {
        ButtonType discard = new ButtonType("Discard changes", ButtonBar.ButtonData.OTHER);
        ButtonType project = new ButtonType("Save project", ButtonBar.ButtonData.OTHER);
        Alert alert = create(owner, unsaved, discard, project);
        Optional<ButtonType> answer = SystemDialogs.of(owner).ask(alert);
        return answer.filter(discard::equals).isPresent()
                || answer.filter(project::equals).isPresent() && save.getAsBoolean();
    }

    static Alert create(Window owner, Unsaved unsaved, ButtonType discard, ButtonType project) {
        ButtonType keep = new ButtonType("Keep this layout", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.WARNING, "", project, discard, keep);
        alert.initOwner(owner);
        alert.setTitle("Changes aren't saved");
        alert.setHeaderText("Changes to " + unsaved.design() + " aren't saved");
        Label text = ThreadViews.wrapped("These are lost if you go on:\n\u2022 "
                + String.join("\n\u2022 ", unsaved.changes())
                + "\n\nSave project keeps the layout so that you can go on with it later. To get a file for the "
                + "machine, keep the layout and choose Save or send\u2026 in the File menu. Sending to the machine "
                + "keeps nothing on this computer.");
        text.setPrefWidth(420);
        alert.getDialogPane().setContent(text);
        ((Button) alert.getDialogPane().lookupButton(discard)).setDefaultButton(false);
        ((Button) alert.getDialogPane().lookupButton(project)).setDefaultButton(false);
        ((Button) alert.getDialogPane().lookupButton(keep)).setDefaultButton(true);
        return alert;
    }
}
