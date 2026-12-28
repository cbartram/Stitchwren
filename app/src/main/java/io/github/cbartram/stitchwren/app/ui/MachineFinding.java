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
        find.setOnAction(_ -> open(owner));
        return List.of(find);
    }

    /**
     * Returns when the dialog is closed, or at once when it is open already.
     *
     * @return whether Enter was still down when the dialog closed
     */
    boolean open(Window over) {
        // The menu of a Mac still works while a dialog is open.
        if (dialog != null) {
            return false;
        }
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        dialog = new FindMachineDialog(over, new FindMachineViewModel(machines, memory, finder, background,
                Platform::runLater, mac));
        try {
            dialog.showAndWait();
            return dialog.closedWithEnterDown();
        } finally {
            dialog = null;
        }
    }
}
