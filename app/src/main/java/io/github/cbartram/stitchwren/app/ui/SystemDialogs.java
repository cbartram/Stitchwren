// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.print.PrintDevice;
import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.control.Dialog;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Everything that would put something on the screen beside the main window, or end the program: the file and folder
 * dialogs of the system, its printers, the dialogs of the app and quitting. A window can be given another one, which a
 * test does, and every part of the app asks {@link #of} for the one of its window.
 *
 * <p>With the system property {@value #NEVER}, which the tests set, the real one refuses all of it.
 */
interface SystemDialogs {
    String NEVER = "stitchwren.noSystemDialogs";

    /** The file to open, or null. */
    File open(FileChooser chooser, Window owner);

    /** The files to open, or null. */
    List<File> openSeveral(FileChooser chooser, Window owner);

    /** The file to save as, or null. */
    File save(FileChooser chooser, Window owner);

    /** The folder, or null. */
    File folder(DirectoryChooser chooser, Window owner);

    PrintDevice printer(Supplier<Window> owner);

    void show(Dialog<?> dialog);

    /** Shows the dialog and waits for the answer. */
    <T> Optional<T> ask(Dialog<T> dialog);

    void quit();

    /** The one of this window, or of the window that it belongs to. Without any, the real one. */
    static SystemDialogs of(Window window) {
        for (Window at = window; at != null; at = at instanceof Stage stage ? stage.getOwner()
                : at instanceof PopupWindow popup ? popup.getOwnerWindow() : null) {
            if (at.getProperties().get(SystemDialogs.class) instanceof SystemDialogs given) {
                return given;
            }
        }
        return REAL;
    }

    SystemDialogs REAL = new SystemDialogs() {
        @Override
        public File open(FileChooser chooser, Window owner) {
            allowed();
            return chooser.showOpenDialog(owner);
        }

        @Override
        public List<File> openSeveral(FileChooser chooser, Window owner) {
            allowed();
            return chooser.showOpenMultipleDialog(owner);
        }

        @Override
        public File save(FileChooser chooser, Window owner) {
            allowed();
            return chooser.showSaveDialog(owner);
        }

        @Override
        public File folder(DirectoryChooser chooser, Window owner) {
            allowed();
            return chooser.showDialog(owner);
        }

        @Override
        public PrintDevice printer(Supplier<Window> owner) {
            allowed();
            return new SystemPrintDevice(owner);
        }

        @Override
        public void show(Dialog<?> dialog) {
            allowed();
            dialog.show();
        }

        @Override
        public <T> Optional<T> ask(Dialog<T> dialog) {
            allowed();
            return dialog.showAndWait();
        }

        @Override
        public void quit() {
            allowed();
            Platform.exit();
        }

        private static void allowed() {
            if (Boolean.getBoolean(NEVER)) {
                throw new IllegalStateException("A test must not show this. Give the window its own SystemDialogs.");
            }
        }
    };
}
