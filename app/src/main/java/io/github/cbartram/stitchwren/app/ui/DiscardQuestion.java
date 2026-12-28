// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel.Unsaved;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.stage.Window;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Asks before unsaved changes are lost. Keeping them is what Enter, Escape and closing the question do.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class DiscardQuestion {
    static boolean ask(Window owner, Unsaved unsaved) {
        ButtonType discard = new ButtonType("Discard changes", ButtonBar.ButtonData.OTHER);
        Alert alert = create(owner, unsaved, discard);
        return alert.showAndWait().filter(discard::equals).isPresent();
    }

    static Alert create(Window owner, Unsaved unsaved, ButtonType discard) {
        ButtonType keep = new ButtonType("Keep this design", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.WARNING, "", discard, keep);
        alert.initOwner(owner);
        alert.setTitle("Changes aren't saved");
        alert.setHeaderText("Changes to " + unsaved.design() + " aren't saved");
        Label text = ThreadViews.wrapped("These are lost if you go on:\n\u2022 "
                + String.join("\n\u2022 ", unsaved.changes())
                + "\n\nTo keep this, choose to keep the design, use Save or send\u2026 and save to a USB drive or a "
                + "folder. Sending to the machine keeps nothing on this computer.");
        text.setPrefWidth(420);
        alert.getDialogPane().setContent(text);
        ((Button) alert.getDialogPane().lookupButton(discard)).setDefaultButton(false);
        ((Button) alert.getDialogPane().lookupButton(keep)).setDefaultButton(true);
        return alert;
    }
}
