// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.ExportViewModel;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Destination;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Format;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Outcome;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

/**
 * Where to save, as what and under which name, with what the check found. It only shows what {@link ExportViewModel}
 * says.
 */
final class ExportDialog extends Dialog<Void> {
    private final ExportViewModel model;
    private final DesignViewModel designs;
    private final Executor background;
    private final VBox places = new VBox(6);
    private final ToggleGroup placeChoice = new ToggleGroup();
    private final RadioButton folderChoice = new RadioButton("A folder");
    private final Label folderPath = hint("");
    private final VBox driveChoices = new VBox(6);
    private final Label noDrive = hint("");
    private Button save;
    private Button eject;
    private Button close;
    private final FindingList findings;
    private final List<Runnable> detach = new ArrayList<>();
    private Path folder;

    ExportDialog(Window owner, ExportViewModel model, DesignViewModel designs, Executor background) {
        this.model = model;
        this.designs = designs;
        this.background = background;
        findings = new FindingList(
                finding -> FixViews.button(finding, model::checkedPlan, model::unit, designs, background));
        initOwner(owner);
        setTitle("Save to USB");
        setResizable(true);

        ButtonType saveType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        ButtonType ejectType = new ButtonType("Eject drive", ButtonBar.ButtonData.LEFT);
        ButtonType closeType = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().setAll(ejectType, saveType, closeType);
        save = (Button) getDialogPane().lookupButton(saveType);
        eject = (Button) getDialogPane().lookupButton(ejectType);
        close = (Button) getDialogPane().lookupButton(closeType);
        keepOpen(save, model::save);
        keepOpen(eject, model::eject);
        save.disableProperty().bind(model.canSaveProperty().not());
        close.disableProperty().bind(model.busyProperty());
        var ejectable = Bindings.createBooleanBinding(() -> model.ejectableProperty().get() != null,
                model.ejectableProperty());
        showWhen(eject, ejectable);
        eject.setMnemonicParsing(false);
        // As wide as the name of the drive needs, up to a point. The tooltip has the whole name.
        ButtonBar.setButtonUniformSize(eject, false);
        eject.setMinWidth(150);
        eject.setMaxWidth(260);
        Tooltip wholeName = new Tooltip();
        eject.setTooltip(wholeName);
        watch(() -> {
            Volume volume = model.ejectableProperty().get();
            String text = volume == null ? "Eject drive" : "Eject " + new Destination.Drive(volume).title();
            eject.setText(text);
            eject.setAccessibleText(text);
            wholeName.setText(text);
        }, model.ejectableProperty());
        eject.disableProperty().bind(model.busyProperty());
        // Escape and the close button of the window wait for a save too.
        setOnCloseRequest(event -> {
            if (model.busyProperty().get()) {
                event.consume();
            }
        });
        setResultConverter(_ -> null);

        VBox form = new VBox(16, summaryPart(), checkPart(), placePart(), formatPart(), namePart());
        form.getStyleClass().add("export-form");
        form.disableProperty().bind(model.busyProperty());
        ScrollPane scroll = new ScrollPane(form);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        ScrollAreas.keyboard(scroll, "What to save and where");
        scroll.setMinHeight(120);
        scroll.setPrefViewportHeight(430);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        VBox content = new VBox(10, scroll, noticePart(), blockedPart(), questionPart(), outcomePart(), stuckPart());
        content.setPrefWidth(500);
        getDialogPane().setContent(content);
        for (String sheet : List.of("main-window.css", "design-facts.css", "export.css")) {
            getDialogPane().getStylesheets().add(ExportDialog.class.getResource(sheet).toExternalForm());
        }
        setOnShown(_ -> Platform.runLater(this::focusPlace));
        watch(() -> {
            if (!model.busyProperty().get()) {
                // Later, when the form and the buttons are enabled again.
                Platform.runLater(this::focusAfterStep);
            }
        }, model.busyProperty());
    }

    /** The chosen drive, or else the first one, or else the folder. */
    private void focusPlace() {
        if (placeChoice.getSelectedToggle() instanceof RadioButton selected) {
            selected.requestFocus();
        } else if (driveChoices.getChildren().isEmpty()) {
            folderChoice.requestFocus();
        } else {
            ((VBox) driveChoices.getChildren().getFirst()).getChildren().getFirst().requestFocus();
        }
    }

    private void focusAfterStep() {
        if (!isShowing() || !model.questionProperty().get().isEmpty()) {
            return;
        }
        if (model.ejectableProperty().get() != null) {
            eject.requestFocus();
        } else if (succeeded(model.savedProperty().get()) || succeeded(model.ejectedProperty().get())) {
            close.requestFocus();
        } else if (!save.isDisabled()) {
            save.requestFocus();
        } else {
            close.requestFocus();
        }
    }

    private static boolean succeeded(Outcome outcome) {
        return outcome != null && outcome.success();
    }

    private Node summaryPart() {
        Label summary = hint("");
        watch(() -> summary.setText(model.summaryProperty().get()), model.summaryProperty());
        return new VBox(6, heading("What is saved"), summary);
    }

    /** Stops watching the view model, which lives longer than the dialog. */
    void detach() {
        detach.forEach(Runnable::run);
    }

    private Node placePart() {
        folderChoice.setToggleGroup(placeChoice);
        folderChoice.setOnAction(_ -> {
            if (folder == null) {
                chooseFolder();
            } else {
                model.select(new Destination.Folder(folder));
            }
            showChoice();
        });
        Button choose = new Button("Choose folder…");
        choose.setOnAction(_ -> chooseFolder());
        noDrive.managedProperty().bind(noDrive.textProperty().isNotEmpty());
        noDrive.visibleProperty().bind(noDrive.textProperty().isNotEmpty());
        watch(() -> noDrive.setText(model.driveStatusProperty().get()), model.driveStatusProperty());
        folderPath.managedProperty().bind(folderPath.textProperty().isNotEmpty());
        places.getChildren().addAll(heading("Where to save"), noDrive, driveChoices,
                folderChoice, folderPath, choose);
        watch(this::showDrives, model.drivesProperty());
        // The first list takes the focus along to its drive, when nobody moved it yet.
        InvalidationListener first = new InvalidationListener() {
            @Override
            public void invalidated(Observable drives) {
                drives.removeListener(this);
                if (folderChoice.isFocused()) {
                    Platform.runLater(ExportDialog.this::focusPlace);
                }
            }
        };
        model.drivesProperty().addListener(first);
        detach.add(() -> model.drivesProperty().removeListener(first));
        watch(this::showChoice, model.destinationProperty());
        return places;
    }

    private Node formatPart() {
        ToggleGroup group = new ToggleGroup();
        VBox part = new VBox(6, heading("Kind of file"));
        for (Format format : Format.values()) {
            RadioButton choice = new RadioButton(format.title());
            choice.setWrapText(true);
            choice.setToggleGroup(group);
            choice.setSelected(format == model.formatProperty().get());
            choice.setOnAction(_ -> model.formatProperty().set(format));
            part.getChildren().add(choice);
        }
        return part;
    }

    private Node namePart() {
        TextField name = new TextField(model.nameProperty().get());
        name.setAccessibleText("File name, without its ending");
        name.textProperty().bindBidirectional(model.nameProperty());
        detach.add(() -> name.textProperty().unbindBidirectional(model.nameProperty()));
        Label result = hint("");
        watch(() -> result.setText("The machine will see: " + model.fileNameProperty().get()),
                model.fileNameProperty());
        Label heading = heading("Name");
        heading.setLabelFor(name);
        return new VBox(6, heading, name, result);
    }

    private Node checkPart() {
        Label status = hint("");
        watch(() -> {
            status.setText(model.checkStatusProperty().get());
            status.setVisible(!status.getText().isEmpty());
            status.setManaged(!status.getText().isEmpty());
        }, model.checkStatusProperty());
        watch(this::showFindings, model.findingsProperty());
        return new VBox(8, heading("Checks"), status, findings, FixViews.undo(designs));
    }

    /** Says by the buttons that a drive isn't chosen anymore, wherever the list of places is scrolled to. */
    private Node noticePart() {
        Label notice = hint("");
        notice.getStyleClass().add("outcome-kind");
        watch(() -> {
            notice.setText(model.noticeProperty().get());
            announce(notice, notice.getText());
        }, model.noticeProperty());
        showWhen(notice, notice.textProperty().isNotEmpty());
        return notice;
    }

    /** Says by the buttons why saving is off, wherever the list of checks is scrolled to. */
    private Node blockedPart() {
        Label blocked = new Label("This design has an error, so it can't be saved. See Checks above.");
        blocked.setWrapText(true);
        blocked.setMinHeight(Region.USE_PREF_SIZE);
        blocked.getStyleClass().add("outcome-kind");
        showWhen(blocked, Bindings.createBooleanBinding(
                () -> PlanValidator.hasErrors(model.findingsProperty().get()), model.findingsProperty()));
        return blocked;
    }

    private Node questionPart() {
        Label question = new Label();
        question.setWrapText(true);
        question.setMinHeight(Region.USE_PREF_SIZE);
        Button keep = new Button("Keep the old file");
        keep.setOnAction(_ -> model.keep());
        Button replace = new Button("Replace it");
        replace.setOnAction(_ -> model.replace());
        VBox part = new VBox(8, question, new javafx.scene.layout.HBox(8, keep, replace));
        part.getStyleClass().addAll("export-box", "question");
        showWhen(part, model.questionProperty().isNotEmpty());
        watch(() -> {
            question.setText(model.questionProperty().get());
            keep.setAccessibleText("Keep the old file. " + question.getText());
            replace.setAccessibleText("Replace it. " + question.getText());
            if (!question.getText().isEmpty()) {
                // The answer that changes nothing is the one under the keys.
                Platform.runLater(keep::requestFocus);
            }
        }, model.questionProperty());
        return part;
    }

    private Node outcomePart() {
        ProgressBar progress = new ProgressBar();
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setAccessibleText("Working");
        Label stepTitle = new Label();
        stepTitle.getStyleClass().add("outcome-kind");
        Label stepMessage = new Label();
        stepMessage.setWrapText(true);
        stepMessage.setMinHeight(Region.USE_PREF_SIZE);
        VBox step = new VBox(4, stepTitle, stepMessage, progress);
        step.getStyleClass().addAll("export-box", "running");
        showWhen(step, model.busyProperty());
        watch(() -> {
            ExportViewModel.Step now = model.runningProperty().get();
            if (now != null) {
                stepTitle.setText(now.title());
                stepMessage.setText(now.message());
                announce(stepMessage, now.title() + " " + now.message());
            }
        }, model.runningProperty());
        VBox part = new VBox(8, step, resultBox(model.savedProperty(), "Saved", "Not saved"),
                resultBox(model.ejectedProperty(), "Ejected", "Not ejected"));
        part.setMinHeight(Region.USE_PREF_SIZE);
        return part;
    }

    /** The way out when a drive doesn't answer. */
    private Node stuckPart() {
        Label kind = new Label("The drive doesn't answer");
        kind.getStyleClass().add("outcome-kind");
        Label message = new Label("The file on the drive may be incomplete and must not be sewn. You can wait longer, "
                + "or close Stitchwren. Changes that aren't saved are then lost.");
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        Button leave = new Button("Close Stitchwren anyway");
        leave.setAccessibleText(leave.getText() + ". " + message.getText());
        leave.setOnAction(_ -> {
            if (model.abandon()) {
                Platform.exit();
            }
        });
        VBox box = new VBox(8, kind, message, leave);
        box.getStyleClass().addAll("export-box", "failure");
        box.setMinHeight(Region.USE_PREF_SIZE);
        showWhen(box, model.stuckProperty());
        watch(() -> {
            if (model.stuckProperty().get()) {
                announce(message, kind.getText() + ". " + message.getText());
                // The dialog was as high as it needed to be without this.
                Platform.runLater(() -> getDialogPane().getScene().getWindow().sizeToScene());
            }
        }, model.stuckProperty());
        return box;
    }

    /** What a save or an eject did. It steps aside while something runs, so that nothing there reads as done. */
    private Node resultBox(ObservableValue<Outcome> result, String good, String bad) {
        Label kind = new Label();
        kind.getStyleClass().add("outcome-kind");
        Label message = new Label();
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        VBox box = new VBox(4, kind, message);
        box.getStyleClass().add("export-box");
        showWhen(box, Bindings.createBooleanBinding(
                () -> result.getValue() != null && !model.busyProperty().get(), result, model.busyProperty()));
        watch(() -> {
            Outcome outcome = result.getValue();
            if (outcome != null) {
                box.getStyleClass().removeAll("success", "failure");
                box.getStyleClass().add(outcome.success() ? "success" : "failure");
                kind.setText(outcome.success() ? good : bad);
                message.setText(outcome.message());
                announce(message, kind.getText() + ": " + outcome.message());
            }
        }, result);
        return box;
    }

    private static void announce(Label label, String text) {
        label.setAccessibleText(text);
        label.notifyAccessibleAttributeChanged(javafx.scene.AccessibleAttribute.TEXT);
    }

    private void showDrives() {
        boolean focused = driveChoices.getChildren().stream()
                .anyMatch(child -> child instanceof VBox drive && drive.getChildren().getFirst().isFocused());
        driveChoices.getChildren().forEach(child -> ((RadioButton) ((VBox) child).getChildren().getFirst())
                .setToggleGroup(null));
        driveChoices.getChildren().setAll(model.drivesProperty().get().stream().map(this::drive).toList());
        showChoice();
        if (focused && placeChoice.getSelectedToggle() instanceof RadioButton selected) {
            selected.requestFocus();
        }
    }

    private Node drive(Volume volume) {
        Destination.Drive destination = new Destination.Drive(volume);
        RadioButton choice = new RadioButton(destination.title());
        choice.setMnemonicParsing(false);
        choice.setWrapText(true);
        choice.setToggleGroup(placeChoice);
        choice.setUserData(volume);
        choice.setOnAction(_ -> {
            model.select(destination);
            showChoice();
        });
        String where = String.format(Locale.ROOT, "%s, %s, %s free of %s", volume.path(), volume.fileSystem(),
                size(volume.free()), size(volume.size()));
        // Two drives can have the same name, so what is read out says where each one is.
        choice.setAccessibleText("USB drive " + destination.title() + ", " + where);
        VBox box = new VBox(2, choice, hint(where));
        volume.hint().ifPresent(advice -> box.getChildren().add(hint(advice)));
        return box;
    }

    private void showChoice() {
        Destination selected = model.destinationProperty().get();
        placeChoice.selectToggle(null);
        if (selected instanceof Destination.Folder(Path path)) {
            folder = path;
            folderChoice.setSelected(true);
        } else if (selected instanceof Destination.Drive(Volume volume)) {
            placeChoice.getToggles().stream()
                    .filter(toggle -> toggle.getUserData() instanceof Volume drive && drive.isSameDrive(volume))
                    .findFirst()
                    .ifPresent(placeChoice::selectToggle);
        }
        folderPath.setText(folder == null ? "" : folder.toString());
    }

    private void showFindings() {
        findings.show(model.findingsProperty().get());
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Choose a folder to save into");
        if (folder != null && folder.toFile().isDirectory()) {
            chooser.setInitialDirectory(folder.toFile());
        }
        File chosen = chooser.showDialog(getDialogPane().getScene().getWindow());
        if (chosen != null) {
            model.select(new Destination.Folder(chosen.toPath()));
        }
        showChoice();
    }

    /** Runs now and whenever the value changes, until the dialog is detached. */
    private void watch(Runnable show, Observable value) {
        InvalidationListener listener = _ -> show.run();
        value.addListener(listener);
        detach.add(() -> value.removeListener(listener));
        show.run();
    }

    private static void keepOpen(Button button, Runnable action) {
        button.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            action.run();
        });
    }

    private static void showWhen(Node node, ObservableBooleanValue shown) {
        node.visibleProperty().bind(shown);
        node.managedProperty().bind(shown);
    }

    private static Label heading(String text) {
        Label heading = new Label(text);
        heading.getStyleClass().add("part-title");
        return heading;
    }

    private static Label hint(String text) {
        Label hint = new Label(text);
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);
        return hint;
    }

    private static String size(long bytes) {
        return bytes >= 1_000_000_000L
                ? String.format(Locale.ROOT, "%.1f GB", bytes / 1e9)
                : String.format(Locale.ROOT, "%.0f MB", bytes / 1e6);
    }
}
