// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.ExportViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.RememberedMachines;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.app.usb.VolumeWatcher;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.wifi.Timeouts;
import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Saving to a drive or a folder and sending to the machine, as a button and as menu items.
 */
final class Exporter implements MenuSource {
    private static final long LONGEST_WAIT_MINUTES = 2;
    /**
     * As long as a send can take once the design is on its way, and the time to connect as room to spare. One that only
     * asks is stopped before this wait.
     */
    static final java.time.Duration LONGEST_SEND =
            Timeouts.DEFAULT.longestFromFirstByte().plus(Timeouts.DEFAULT.connect());
    private static final Duration LONGEST_LOOK = Duration.seconds(15);

    /** Runs saves and ejects. Not a daemon, so the program doesn't end in the middle of one. */
    private final ExecutorService saving =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().name("design-save").daemon(false).factory());
    /** Runs sends. A thread of this kind closes its connection when it is interrupted, so a send can be stopped. */
    private final ExecutorService sending =
            Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("design-send").factory());
    private final Window owner;
    private final MachineFinding finding;
    private final DesignViewModel designs;
    private final Executor background;
    private final VolumeService volumes = VolumeService.forThisComputer();
    private final ExportViewModel model;
    /** The open dialog, or null. */
    private ExportDialog dialog;
    /** Whether Enter is down in the main window, which it is when Enter opens the dialog. */
    private final HeldEnter enter = new HeldEnter();

    Exporter(Window owner, DesignViewModel designs, MachineViewModel machines, RememberedMachines memory,
             MachineFinding finding, Executor background) {
        this.owner = owner;
        this.finding = finding;
        this.designs = designs;
        this.background = background;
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
        model = new ExportViewModel(designs, machines, volumes, Disk.system(), background, saving,
                Platform::runLater,
                new ExportViewModel.Wireless(memory, new MachineSender()::send, sending));
        PauseTransition limit = new PauseTransition(Duration.millis(ExportViewModel.LONGEST_STEP.toMillis()));
        limit.setOnFinished(_ -> model.noAnswer());
        model.busyProperty().addListener((_, _, busy) -> {
            if (busy) {
                limit.playFromStart();
            } else {
                limit.stop();
            }
        });
        // Also when the system ends the program, such as at a log out.
        Runtime.getRuntime().addShutdownHook(new Thread(this::awaitSaves));
    }

    Button button() {
        Button button = new Button("Save or send…");
        button.setOnAction(_ -> show());
        button.disableProperty().bind(designs.planProperty().isNull());
        return button;
    }

    @Override
    public List<MenuItem> fileItems() {
        MenuItem save = new MenuItem("Save or send…");
        save.setAccelerator(KeyCombination.valueOf("Shortcut+E"));
        save.setOnAction(_ -> show());
        save.disableProperty().bind(designs.planProperty().isNull());

        MenuItem undo = new MenuItem("Undo the last fix");
        undo.setAccelerator(KeyCombination.valueOf("Shortcut+Z"));
        undo.setOnAction(_ -> designs.undoFix());
        undo.setDisable(true);
        designs.fixedProperty().addListener((_, _, fixed) -> undo.setDisable(fixed.isEmpty()));
        return List.of(save, undo);
    }

    /** Whether the app may close now. While a save, an eject or a send runs, its dialog comes to the front instead. */
    boolean mayLeave() {
        return model.mayLeave(() -> {
            if (dialog != null && dialog.getDialogPane().getScene().getWindow() instanceof Stage stage) {
                stage.toFront();
                stage.requestFocus();
            }
        });
    }

    /** Whether the person closed the app although a save or an eject didn't end. */
    boolean abandoned() {
        return model.abandoned();
    }

    /**
     * Waits for a save, an eject or a send that still runs, unless a drive was given up on. No new one starts after
     * this.
     */
    void awaitSaves() {
        // Only the end of the program by the system gets here while a send runs. What only asks is stopped.
        model.abandonSend();
        saving.shutdown();
        sending.shutdown();
        if (model.abandoned()) {
            return;
        }
        try {
            if (!saving.awaitTermination(LONGEST_WAIT_MINUTES, TimeUnit.MINUTES)
                    || !sending.awaitTermination(LONGEST_SEND.toMillis(), TimeUnit.MILLISECONDS)) {
                System.getLogger(Exporter.class.getName())
                        .log(System.Logger.Level.ERROR, "A save, an eject or a send didn't end in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Opens the dialog, and watches the drives for as long as it is open. */
    private void show() {
        // The menu of a Mac still works while a dialog is open.
        if (dialog != null || designs.planProperty().get() == null) {
            return;
        }
        model.start();
        dialog = new ExportDialog(owner, model, designs, background, finding::open);
        dialog.openedWithEnter(enter.isDown());
        // The release goes to the dialog.
        enter.released();
        VolumeWatcher watcher = VolumeWatcher.start(volumes,
                drives -> Platform.runLater(() -> model.showDrives(drives)));
        // A list that fails or hangs never arrives, and then the dialog has to stop saying that it is looking.
        PauseTransition patience = new PauseTransition(LONGEST_LOOK);
        patience.setOnFinished(_ -> model.drivesNotListed());
        patience.play();
        ChangeListener<Volume> ejected = (_, before, after) -> {
            if (before != null && after == null) {
                watcher.refresh();
            }
        };
        model.ejectableProperty().addListener(ejected);
        ExportDialog shown = dialog;
        finding.menuGoesThrough(shown::findMachine);
        shown.setOnHidden(_ -> {
            dialog = null;
            finding.menuGoesThrough(null);
            patience.stop();
            model.ejectableProperty().removeListener(ejected);
            watcher.close();
            shown.detach();
            model.stop();
        });
        dialog.show();
    }
}
