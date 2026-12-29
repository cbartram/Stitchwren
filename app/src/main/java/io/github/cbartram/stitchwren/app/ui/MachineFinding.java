// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.FindMachineViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.RememberedMachines;
import io.github.cbartram.stitchwren.wifi.search.Finder;
import io.github.cbartram.stitchwren.wifi.search.MachineSearch;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.scene.control.MenuItem;
import javafx.stage.Window;

/**
 * Brings "Find my machine…" to the File menu, and opens it for whoever needs a machine.
 */
final class MachineFinding implements MenuSource {
    private final Window owner;
    private final MachineViewModel machines;
    private final RememberedMachines memory;
    private final Executor background;
    private final Finder finder;
    /** The open dialog, or null. */
    private FindMachineDialog dialog;
    /** What the menu item does while a window that offers the same is open, or null. */
    private Runnable instead;

    MachineFinding(Window owner, MachineViewModel machines, RememberedMachines memory, Executor background) {
        this(owner, machines, memory, background, MachineSearch.ofThisComputer());
    }

    MachineFinding(Window owner, MachineViewModel machines, RememberedMachines memory, Executor background,
                   Finder finder) {
        this.finder = finder;
        this.owner = owner;
        this.machines = machines;
        this.memory = memory;
        this.background = background;
    }

    @Override
    public List<MenuItem> fileItems() {
        MenuItem find = new MenuItem("Find my machine…");
        find.setOnAction(_ -> {
            if (instead == null) {
                open(owner);
            } else {
                instead.run();
            }
        });
        return List.of(find);
    }

    /**
     * Sends the menu item, which also works on a Mac while a dialog is open, the way of that dialog's own button, so
     * that what the dialog does around it happens too.
     *
     * @param way the way of the open dialog, or null when it is gone
     */
    void menuGoesThrough(Runnable way) {
        instead = way;
    }

    /**
     * How the dialog was left.
     *
     * @param picked    whether the person picked a machine and confirmed it
     * @param enterDown whether Enter was still down
     */
    record Closed(boolean picked, boolean enterDown) {
    }

    /** Returns when the dialog is closed, or at once when it is open already, with nothing picked. */
    Closed open(Window over) {
        // The menu of a Mac still works while a dialog is open.
        if (dialog != null) {
            return new Closed(false, false);
        }
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        dialog = new FindMachineDialog(over, new FindMachineViewModel(machines, memory, finder, background,
                Platform::runLater, mac));
        try {
            SystemDialogs.of(over).ask(dialog);
            return new Closed(dialog.picked(), dialog.closedWithEnterDown());
        } finally {
            dialog = null;
        }
    }
}
