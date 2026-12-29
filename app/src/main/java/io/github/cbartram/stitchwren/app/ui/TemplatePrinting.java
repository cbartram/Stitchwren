// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.print.PaperSize;
import io.github.cbartram.stitchwren.app.print.PrintViewModel;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;

/**
 * The menu item "Print a template…" and its dialog.
 */
final class TemplatePrinting implements MenuSource {
    private final Window owner;
    private final DesignViewModel designs;
    private final PrintViewModel model;
    /** Whether Enter is down in the main window, which it is when Enter opens the dialog. */
    private final HeldEnter enter = new HeldEnter();
    /** The open dialog, or null. */
    private PrintDialog dialog;

    TemplatePrinting(Window owner, DesignViewModel designs, MachineViewModel machines, Executor background) {
        this.owner = owner;
        this.designs = designs;
        model = new PrintViewModel(designs, machines, PageNodes::textWidth, background, Platform::runLater,
                PaperSize.usualFor(Locale.getDefault()));
        owner.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                enter.pressed();
            }
        });
        owner.addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                enter.released();
            }
        });
    }

    @Override
    public List<MenuItem> fileItems() {
        MenuItem print = new MenuItem("Print a template…");
        print.setAccelerator(KeyCombination.valueOf("Shortcut+P"));
        print.setOnAction(_ -> show());
        print.disableProperty().bind(designs.planProperty().isNull());
        return List.of(print);
    }

    private void show() {
        // The menu of a Mac still works while a dialog is open.
        if (dialog != null || designs.planProperty().get() == null) {
            return;
        }
        model.start();
        PrintDialog shown = new PrintDialog(owner, model,
                SystemDialogs.of(owner).printer(() -> dialog.getDialogPane().getScene().getWindow()));
        dialog = shown;
        shown.openedWithEnter(enter.isDown());
        // The release goes to the dialog.
        enter.released();
        shown.setOnHidden(_ -> {
            dialog = null;
            shown.detach();
            model.stop();
        });
        SystemDialogs.of(owner).show(shown);
    }
}
