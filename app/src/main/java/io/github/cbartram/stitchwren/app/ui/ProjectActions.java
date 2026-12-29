// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.ProjectViewModel;
import io.github.cbartram.stitchwren.app.model.ProjectViewModel.Consent;
import io.github.cbartram.stitchwren.app.model.ProjectViewModel.Outcome;
import io.github.cbartram.stitchwren.app.model.ShortText;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * The menu items for projects, with the choice of a file and the questions and messages about saving.
 */
final class ProjectActions implements MenuSource {
    private static final long STUCK_NANOS = TimeUnit.MINUTES.toNanos(1);
    private static final long LONGEST_WAIT_MINUTES = 2;
    private static final int LONGEST_IN_MENU = 40;

    /** Not a daemon, so the program doesn't end in the middle of a save. */
    private final ExecutorService saving =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().name("project-save").daemon(false).factory());
    private final Window owner;
    private final DesignViewModel designs;
    private final ProjectViewModel model;
    private long started;
    private boolean abandoned;

    ProjectActions(Window owner, DesignViewModel designs, SettingsStore store) {
        this.owner = owner;
        this.designs = designs;
        this.model = new ProjectViewModel(designs, store, Disk.system(), VolumeService.forThisComputer(), saving,
                Platform::runLater);
        model.busyProperty().addListener((_, _, busy) -> {
            if (busy) {
                started = System.nanoTime();
            }
        });
        // Also when the system ends the program, such as at a log out.
        Runtime.getRuntime().addShutdownHook(new Thread(this::awaitSaves));
    }

    @Override
    public List<MenuItem> fileItems() {
        Menu recent = new Menu("Open recent");
        list(recent, model.recentProperty().get());
        model.recentProperty().addListener((_, _, files) -> list(recent, files));

        MenuItem save = new MenuItem("Save project");
        save.setAccelerator(KeyCombination.valueOf("Shortcut+S"));
        save.setOnAction(_ -> save());
        MenuItem saveAs = new MenuItem("Save project as…");
        saveAs.setAccelerator(KeyCombination.valueOf("Shortcut+Shift+S"));
        saveAs.setOnAction(_ -> saveAs());
        for (MenuItem item : List.of(save, saveAs)) {
            item.disableProperty().bind(designs.designProperty().isNull().or(model.busyProperty()));
        }
        return List.of(recent, save, saveAs, new SeparatorMenuItem());
    }

    /** The sign that a project is being written, and what was saved where, for a short while. */
    Node status() {
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(16, 16);
        spinner.setMinSize(16, 16);
        Label text = new Label();
        text.setWrapText(true);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(8, spinner, text);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        HBox.setHgrow(row, Priority.ALWAYS);
        PauseTransition gone = new PauseTransition();
        gone.setOnFinished(_ -> row.setVisible(false));
        row.setVisible(false);
        model.noticeProperty().addListener((_, _, notice) -> {
            gone.stop();
            row.setVisible(notice != null);
            if (notice == null) {
                return;
            }
            text.setText(notice.text());
            row.setAccessibleText(notice.text());
            spinner.setVisible(notice.saving());
            spinner.setManaged(notice.saving());
            if (!notice.saving()) {
                // Longer when there is more to read.
                gone.setDuration(Duration.seconds(notice.first() ? 20 : 8));
                gone.playFromStart();
            }
        });
        return row;
    }

    private void list(Menu menu, List<Path> files) {
        menu.getItems().setAll(files.stream().map(file -> {
            MenuItem item = new MenuItem(recentTitle(file));
            // A name of a file can hold the underscore that would else mark a key.
            item.setMnemonicParsing(false);
            item.setOnAction(_ -> designs.open(file));
            return item;
        }).toList());
        menu.setDisable(files.isEmpty());
    }

    /** The name of a project and its folder, both short enough for a menu. */
    static String recentTitle(Path file) {
        String name = ShortText.middle(String.valueOf(file.getFileName()), LONGEST_IN_MENU);
        return file.getParent() == null
                ? name
                : name + " (" + ShortText.middle(file.getParent().toString(), LONGEST_IN_MENU) + ")";
    }

    private void save() {
        model.file().or(() -> choose(model.suggestedName(), Optional.empty())).ifPresent(this::save);
    }

    private void saveAs() {
        choose(model.suggestedName(), Optional.empty()).ifPresent(this::save);
    }

    private void save(Path target) {
        save(new Next(target, Set.of()));
    }

    private void save(Next now) {
        model.save(now.target(), now.consent(), outcome -> after(now, outcome).ifPresent(this::save));
    }

    /**
     * Saves and returns once it is done, for a question whose answer depends on it.
     *
     * @return whether the project was saved
     */
    boolean saveAndWait() {
        if (model.busyProperty().get()) {
            show(Alert.AlertType.WARNING, "The project is still being saved", "Try again in a moment.");
            return false;
        }
        Optional<Next> next = model.file()
                .or(() -> choose(model.suggestedName(), Optional.empty()))
                .map(file -> new Next(file, Set.of()));
        while (next.isPresent()) {
            Optional<Outcome> outcome = saveShowingProgress(next.get());
            if (outcome.isEmpty()) {
                return false;
            }
            next = after(next.get(), outcome.get());
            if (outcome.get() instanceof Outcome.Saved) {
                return true;
            }
        }
        return false;
    }

    /** Nothing, when the person stopped waiting. The save then goes on. */
    private Optional<Outcome> saveShowingProgress(Next next) {
        ButtonType stop = new ButtonType("Stop waiting", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert progress = new Alert(Alert.AlertType.INFORMATION, "", stop);
        progress.initOwner(owner);
        progress.setTitle("Saving");
        progress.setHeaderText("Saving the project…");
        Outcome[] result = new Outcome[1];
        boolean[] stopped = new boolean[1];
        boolean begun = model.save(next.target(), next.consent(), outcome -> {
            if (!stopped[0]) {
                result[0] = outcome;
                progress.close();
            } else if (!(outcome instanceof Outcome.Saved)) {
                show(Alert.AlertType.ERROR, "The project wasn't saved", ProjectViewModel.whyNot(outcome));
            }
        });
        if (begun) {
            SystemDialogs.of(owner).ask(progress);
            stopped[0] = result[0] == null;
        }
        return Optional.ofNullable(result[0]);
    }

    /** Where to save once more, and what the person agreed to for that place. */
    private record Next(Path target, Set<Consent> consent) {
        Next and(Consent more) {
            Set<Consent> all = EnumSet.of(more);
            all.addAll(consent);
            return new Next(target, all);
        }
    }

    /** What follows the end of a save: nothing, or another save. */
    private Optional<Next> after(Next tried, Outcome outcome) {
        return switch (outcome) {
            case Outcome.Saved(Path file, List<String> notes) -> {
                if (!notes.isEmpty()) {
                    show(Alert.AlertType.INFORMATION, file.getFileName() + " was saved", String.join("\n", notes));
                }
                yield Optional.empty();
            }
            case Outcome.Failed(String message) -> {
                show(Alert.AlertType.ERROR, "The project wasn't saved", message);
                yield Optional.empty();
            }
            case Outcome.ChangedSince(Path file) -> {
                ButtonType replace = action("Replace it");
                ButtonType copy = action("Save a copy…");
                yield answered(changedQuestion(owner, file, replace, copy), tried.and(Consent.REPLACE_CHANGED),
                        replace, copy, () -> chooseCopy(file));
            }
            case Outcome.ChangedMeanwhile(Path file) -> {
                ButtonType replace = action("Replace it");
                ButtonType copy = action("Save a copy…");
                yield answered(meanwhileQuestion(owner, file, replace, copy), tried.and(Consent.REPLACE_CHANGED),
                        replace, copy, () -> chooseCopy(file));
            }
            case Outcome.Unreadable(Path file) -> {
                ButtonType replace = action("Replace it");
                ButtonType copy = action("Save a copy…");
                yield answered(unreadableQuestion(owner, file, replace, copy), tried.and(Consent.REPLACE_UNREADABLE),
                        replace, copy, () -> chooseCopy(file));
            }
            case Outcome.Missing(Path file) -> {
                ButtonType here = action("Save it here again");
                ButtonType elsewhere = action("Save somewhere else…");
                yield answered(missingQuestion(owner, file, here, elsewhere), tried.and(Consent.REPLACE_CHANGED),
                        here, elsewhere, () -> choose(String.valueOf(file.getFileName()), Optional.empty()));
            }
            case Outcome.OnDrive(Path file) -> {
                ButtonType here = action("Save here anyway");
                ButtonType elsewhere = action("Choose another place…");
                yield answered(driveQuestion(owner, file, here, elsewhere), tried.and(Consent.ON_DRIVE),
                        here, elsewhere, () -> choose(String.valueOf(file.getFileName()), Optional.empty()));
            }
        };
    }

    private static ButtonType action(String title) {
        return new ButtonType(title, ButtonBar.ButtonData.OTHER);
    }

    /** Asks, and gives the save that the answer stands for. */
    private Optional<Next> answered(Alert question, Next goOn, ButtonType onward, ButtonType other,
                                    Supplier<Optional<Path>> another) {
        Optional<ButtonType> answer = SystemDialogs.of(owner).ask(question);
        if (answer.filter(onward::equals).isPresent()) {
            return Optional.of(goOn);
        }
        if (answer.filter(other::equals).isPresent()) {
            return another.get().map(target -> new Next(target, Set.of()));
        }
        return Optional.empty();
    }

    static Alert changedQuestion(Window owner, Path file, ButtonType replace, ButtonType copy) {
        return question(owner, "The project was changed", file.getFileName() + " isn't as you left it",
                "Another program or computer may have saved over this project, or the drive damaged it. If you "
                + "replace it, what is in it is lost. With a copy under another name you keep both.", replace, copy);
    }

    static Alert meanwhileQuestion(Window owner, Path file, ButtonType replace, ButtonType copy) {
        return question(owner, "The file changed", file.getFileName() + " changed while the question was open",
                "Another program or computer may be saving to this file. If you replace it, what is in it now is "
                + "lost. With a copy under another name you keep both.", replace, copy);
    }

    static Alert unreadableQuestion(Window owner, Path file, ButtonType replace, ButtonType copy) {
        return question(owner, "The file can't be read", file.getFileName() + " can't be read",
                "Stitchwren can't tell what is in this file or which version made it. It may be damaged, or it may "
                + "not be a project. If you replace it, what is in it is lost.", replace, copy);
    }

    static Alert missingQuestion(Window owner, Path file, ButtonType here, ButtonType elsewhere) {
        return question(owner, "The project isn't there", file.getFileName() + " isn't where it was",
                "It was moved, renamed or deleted, or its drive is gone. It was in "
                + file.toAbsolutePath().getParent() + ".", here, elsewhere);
    }

    static Alert driveQuestion(Window owner, Path file, ButtonType here, ButtonType elsewhere) {
        return question(owner, "This is a USB drive", "The machine can't read a project",
                file.getFileName() + " would be on a USB drive. The machine doesn't find a project there. To sew the "
                + "design, use Save or send\u2026 and save it to the drive.", here, elsewhere);
    }

    static Alert overwriteQuestion(Window owner, Path file, ButtonType replace) {
        return question(owner, "Replace the file", "Replace " + file.getFileName() + "?",
                "There is a file with this name already. If you replace it, what is in it is lost.", replace);
    }

    static Alert closeQuestion(Window owner, ButtonType close) {
        return question(owner, "Saving the project doesn't end", "Close anyway?",
                "The project may not be saved. An older project file stays as it was.", close);
    }

    /** A question before something is replaced or lost. Cancel is what Enter, Escape and closing the question do. */
    private static Alert question(Window owner, String title, String header, String detail, ButtonType... actions) {
        ButtonType cancel = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.WARNING, "", actions);
        alert.getButtonTypes().add(cancel);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(header);
        var text = ThreadViews.wrapped(detail);
        text.setPrefWidth(440);
        alert.getDialogPane().setContent(text);
        for (ButtonType action : actions) {
            ((Button) alert.getDialogPane().lookupButton(action)).setDefaultButton(false);
        }
        ((Button) alert.getDialogPane().lookupButton(cancel)).setDefaultButton(true);
        return alert;
    }

    static Alert message(Window owner, Alert.AlertType type, String header, String detail) {
        Alert alert = new Alert(type);
        alert.initOwner(owner);
        alert.setTitle("Project");
        alert.setHeaderText(header);
        var text = ThreadViews.wrapped(detail);
        text.setPrefWidth(440);
        alert.getDialogPane().setContent(text);
        return alert;
    }

    private void show(Alert.AlertType type, String header, String detail) {
        SystemDialogs.of(owner).ask(message(owner, type, header, detail));
    }

    private Optional<Path> chooseCopy(Path project) {
        return choose(model.suggestedCopyName(project), Optional.ofNullable(project.toAbsolutePath().getParent()));
    }

    /**
     * The file that the person picks for a project, or nothing when they cancel.
     *
     * @param folder where the dialog starts, or else the folder of the last project
     */
    private Optional<Path> choose(String suggested, Optional<Path> folder) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save the project");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Stitchwren projects", "*." + ProjectFiles.EXTENSION));
        chooser.setInitialFileName(suggested);
        // Never the folder of the opened design, which may be on the drive for the machine. Without a last project
        // the documents folder is named, so that the system doesn't offer what some other dialog used.
        Path home = Path.of(System.getProperty("user.home"));
        folder.or(model::lastFolder)
                .or(() -> Optional.of(home.resolve("Documents")).filter(Files::isDirectory))
                .map(Path::toFile)
                .ifPresent(chooser::setInitialDirectory);
        File chosen;
        try {
            chosen = SystemDialogs.of(owner).save(chooser, owner);
        } catch (IllegalArgumentException e) {
            // The folder went away since it was last looked at.
            chooser.setInitialDirectory(null);
            chosen = SystemDialogs.of(owner).save(chooser, owner);
        }
        if (chosen == null) {
            return Optional.empty();
        }
        Path file = ProjectViewModel.withExtension(chosen.toPath());
        // The chooser only asked about the name that it knew.
        if (!file.equals(chosen.toPath()) && Files.exists(file)) {
            ButtonType replace = action("Replace it");
            Alert overwrite = overwriteQuestion(owner, file, replace);
            if (SystemDialogs.of(owner).ask(overwrite).filter(replace::equals).isEmpty()) {
                return Optional.empty();
            }
        }
        return Optional.of(file);
    }

    /** Whether the app may close now. A save that doesn't end can be given up on after a minute. */
    boolean mayLeave() {
        if (!model.busyProperty().get()) {
            return true;
        }
        if (System.nanoTime() - started < STUCK_NANOS) {
            show(Alert.AlertType.INFORMATION, "The project is still being saved", "Close again in a moment.");
            return false;
        }
        ButtonType close = action("Close anyway");
        abandoned = SystemDialogs.of(owner).ask(closeQuestion(owner, close)).filter(close::equals).isPresent();
        return abandoned;
    }

    boolean abandoned() {
        return abandoned;
    }

    /** Waits until a project that is being saved is complete. */
    void awaitSaves() {
        saving.shutdown();
        if (abandoned) {
            return;
        }
        try {
            if (!saving.awaitTermination(LONGEST_WAIT_MINUTES, TimeUnit.MINUTES)) {
                System.getLogger(ProjectActions.class.getName())
                        .log(System.Logger.Level.ERROR, "Saving a project didn't end in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
