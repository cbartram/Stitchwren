// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.print.PaperSize;
import io.github.cbartram.stitchwren.app.print.PrintDevice;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogEvent;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/**
 * Shows nothing and notes what was asked for. Every chooser is cancelled, every dialog of the app is closed at once
 * without an answer, and the printer prints nothing.
 */
final class FakeDialogs implements SystemDialogs {
    final List<String> asked = new ArrayList<>();

    @Override
    public File open(FileChooser chooser, Window owner) {
        asked.add("open: " + chooser.getTitle());
        return null;
    }

    @Override
    public List<File> openSeveral(FileChooser chooser, Window owner) {
        asked.add("open several: " + chooser.getTitle());
        return null;
    }

    @Override
    public File save(FileChooser chooser, Window owner) {
        asked.add("save: " + chooser.getTitle());
        return null;
    }

    @Override
    public File folder(DirectoryChooser chooser, Window owner) {
        asked.add("folder: " + chooser.getTitle());
        return null;
    }

    @Override
    public PrintDevice printer(Supplier<Window> owner) {
        asked.add("printer");
        return new PrintDevice() {
            @Override
            public boolean canAsk() {
                return true;
            }

            @Override
            public Optional<Job> ask(PaperSize paper) {
                asked.add("print dialog");
                return Optional.empty();
            }
        };
    }

    @Override
    public void show(Dialog<?> dialog) {
        asked.add("dialog: " + dialog.getTitle());
        close(dialog);
    }

    @Override
    public <T> Optional<T> ask(Dialog<T> dialog) {
        show(dialog);
        return Optional.empty();
    }

    @Override
    public void quit() {
        asked.add("quit");
    }

    private static void close(Dialog<?> dialog) {
        if (dialog.getOnHidden() != null) {
            dialog.getOnHidden().handle(new DialogEvent(dialog, DialogEvent.DIALOG_HIDDEN));
        }
    }
}
