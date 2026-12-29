// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.ExportViewModel;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Destination;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Format;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Outcome;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Sent;
import io.github.cbartram.stitchwren.app.model.MachineText;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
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
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Screen;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

/**
 * Where to save or send, as what and under which name, with what the check found. It only shows what
 * {@link ExportViewModel} says.
 */
final class ExportDialog extends Dialog<Void> {
    private static final double WIDTH = 500;
    /** The height of what is between the title and the buttons, where the screen has room for it. */
    private static final double HEIGHT = 650;
    private static final double LEAST_HEIGHT = 300;
    /** What the title, the buttons and a little air around the window take of the screen. */
    private static final double AROUND = 130;

    private final ExportViewModel model;
    private final DesignViewModel designs;
    private final Executor background;
    private final Function<Window, MachineFinding.Closed> findMachine;
    private final VBox machineChoice = new VBox(6);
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
    private VBox content;
    /** The part of the screen that the dialog has to stay inside of. */
    private Rectangle2D screen;
    private Button stop;
    private final HeldEnter enter = new HeldEnter();

    /**
     * @param findMachine opens "Find my machine" over a window, returns when it is closed, and says how it was left
     */
    ExportDialog(Window owner, ExportViewModel model, DesignViewModel designs, Executor background,
                 Function<Window, MachineFinding.Closed> findMachine) {
        this.findMachine = findMachine;
        this.model = model;
        this.designs = designs;
        this.background = background;
        findings = new FindingList(
                finding -> FixViews.button(finding, model::checkedPlan, model::unit, designs, background));
        initOwner(owner);
        setTitle("Save or send");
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
        watch(() -> save.setText(toMachine() ? "Send" : "Save"), model.destinationProperty());
        // Escape and the close button of the window wait for a save too. They stop a send that can still be stopped.
        setOnCloseRequest(event -> {
            if (model.busyProperty().get()) {
                event.consume();
                model.cancel();
            }
        });
        // The window of a dialog hides although the dialog refused to close, unless its own request is consumed.
        getDialogPane().getScene().getWindow().addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (model.busyProperty().get()) {
                event.consume();
                model.cancel();
            }
        });
        guardKeys();
        setResultConverter(_ -> null);

        VBox form = new VBox(16, summaryPart(), checkPart(), placePart(), formatPart(), namePart());
        form.getStyleClass().add("export-form");
        form.disableProperty().bind(model.busyProperty());
        ScrollPane scroll = new ScrollPane(form);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        ScrollAreas.keyboard(scroll, "What to save and where");
        scroll.setMinHeight(120);
        // It takes what is left, so that what a save or a send says below it comes first.
        scroll.setPrefViewportHeight(120);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        content = new VBox(10, scroll, belowPart(noticePart(), blockedPart(), questionPart(), outcomePart(),
                sentPart(), heldPart(), stuckPart()));
        content.setPrefWidth(WIDTH);
        // The window doesn't grow with what a save or a send says. The parts above and below share this height.
        fitInto(screenOf(owner).getVisualBounds());
        content.setMinHeight(0);
        getDialogPane().setContent(content);
        for (String sheet : List.of("main-window.css", "design-facts.css", "export.css")) {
            getDialogPane().getStylesheets().add(ExportDialog.class.getResource(sheet).toExternalForm());
        }
        setOnShown(_ -> {
            // It opens beside the main window, which may be near an edge of the screen.
            Point2D inside = keptInside(new Rectangle2D(getX(), getY(), getWidth(), getHeight()), screen);
            setX(inside.getX());
            setY(inside.getY());
            Platform.runLater(this::focusPlace);
        });
        keepPlacesInView(scroll);
        watch(this::describeOutcome, model.savedProperty());
        watch(this::describeOutcome, model.sentProperty());
        watch(this::describeOutcome, model.ejectedProperty());
        watch(this::describeOutcome, model.heldProperty());
        watch(() -> {
            if (!model.busyProperty().get()) {
                // Later, when the form and the buttons are enabled again.
                Platform.runLater(this::focusAfterStep);
            }
        }, model.busyProperty());
    }

    /** As high as there is room for, so that the buttons stay on the screen. */
    static double contentHeight(double screenHeight) {
        return Math.clamp(screenHeight - AROUND, LEAST_HEIGHT, HEIGHT);
    }

    /** Takes its height from the screen that it is going to be on. */
    void fitInto(Rectangle2D visible) {
        screen = visible;
        content.setPrefHeight(contentHeight(visible.getHeight()));
    }

    /** Where a window has to be so that it is inside the screen. One that is too large starts at the top and left. */
    static Point2D keptInside(Rectangle2D window, Rectangle2D screen) {
        return new Point2D(
                Math.max(screen.getMinX(), Math.min(window.getMinX(), screen.getMaxX() - window.getWidth())),
                Math.max(screen.getMinY(), Math.min(window.getMinY(), screen.getMaxY() - window.getHeight())));
    }

    private static Screen screenOf(Window owner) {
        return owner == null ? Screen.getPrimary() : Screen
                .getScreensForRectangle(owner.getX(), owner.getY(), owner.getWidth(), owner.getHeight())
                .stream()
                .findFirst()
                .orElse(Screen.getPrimary());
    }

    /**
     * Takes over an Enter that opened the dialog and may still be held, so that it presses nothing here.
     */
    void openedWithEnter(boolean held) {
        enter.carriedOver(held);
    }

    /**
     * Puts the list of places at the top of the form once for each new result. The result takes its room over several
     * passes of the layout, so the heights are followed until the person scrolls, clicks or presses a key.
     */
    private void keepPlacesInView(ScrollPane scroll) {
        BooleanProperty following = new SimpleBooleanProperty();
        Runnable place = () -> Platform.runLater(() -> {
            if (following.get()) {
                showPlaces(scroll);
            }
        });
        for (var result : List.of(model.savedProperty(), model.sentProperty())) {
            watch(() -> {
                if (result.get() != null) {
                    following.set(true);
                    place.run();
                }
            }, result);
        }
        // Not the viewport bounds or those of the places, which also change with scrolling and with the focus.
        scroll.heightProperty().addListener((_, _, _) -> place.run());
        ((Region) scroll.getContent()).heightProperty().addListener((_, _, _) -> place.run());
        for (var own : List.of(KeyEvent.KEY_PRESSED, MouseEvent.MOUSE_PRESSED, ScrollEvent.SCROLL)) {
            getDialogPane().addEventFilter(own, _ -> following.set(false));
        }
    }

    private void showPlaces(ScrollPane scroll) {
        if (model.busyProperty().get()) {
            return;
        }
        double range = scroll.getContent().getLayoutBounds().getHeight() - scroll.getViewportBounds().getHeight();
        if (range > 0) {
            scroll.setVvalue(Math.clamp(places.getBoundsInParent().getMinY() / range, 0, 1));
        }
    }

    /** What stands below the form, in an area of its own that scrolls when there is much to say. */
    private static Node belowPart(Node... parts) {
        VBox box = new VBox(10, parts);
        // A scroll pane asks for the height of its content without a width, which counts every wrapped text as one line.
        ScrollPane below = new ScrollPane(box) {
            @Override
            public Orientation getContentBias() {
                return Orientation.HORIZONTAL;
            }

            @Override
            protected double computePrefHeight(double width) {
                double inner = (width > 0 ? width : WIDTH) - snappedLeftInset() - snappedRightInset();
                return snappedTopInset() + box.prefHeight(inner) + snappedBottomInset();
            }
        };
        ScrollAreas.keyboard(below, "What happened");
        // Only something to scroll is worth the focus.
        below.focusTraversableProperty().bind(Bindings.createBooleanBinding(
                () -> box.getHeight() > below.getViewportBounds().getHeight() + 1,
                box.heightProperty(), below.viewportBoundsProperty()));
        ScrollAreas.followFocus(below);
        below.setMinHeight(0);
        var any = Bindings.createBooleanBinding(
                () -> box.getChildren().stream().anyMatch(Node::isVisible),
                box.getChildren().stream().map(Node::visibleProperty).toArray(Observable[]::new));
        showWhen(below, any);
        return below;
    }

    /**
     * A screen reader only names the button that gets the focus after a step, so the buttons carry the outcome as their
     * help.
     */
    private void describeOutcome() {
        StringBuilder outcome = new StringBuilder();
        Sent sent = model.sentProperty().get();
        if (sent != null) {
            outcome.append(sent.kind().title()).append(": ").append(sent.message()).append(' ');
        }
        for (Outcome done : new Outcome[] {model.savedProperty().get(), model.ejectedProperty().get()}) {
            if (done != null) {
                outcome.append(done.message()).append(' ');
            }
        }
        outcome.append(model.heldProperty().get());
        String help = outcome.toString().strip();
        for (Button button : List.of(close, save, eject)) {
            button.setAccessibleHelp(help);
        }
    }

    private void guardKeys() {
        getDialogPane().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                if (enter.pressed()) {
                    event.consume();
                }
            } else if (event.getCode() == KeyCode.ESCAPE && model.busyProperty().get()) {
                event.consume();
                model.cancel();
            }
        });
        getDialogPane().addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                enter.released();
            }
        });
        // The release of a key is lost when another window takes over.
        getDialogPane().getScene().windowProperty().flatMap(Window::focusedProperty)
                .addListener((_, _, focused) -> {
                    if (Boolean.FALSE.equals(focused)) {
                        enter.released();
                    }
                });
    }

    private boolean toMachine() {
        return model.destinationProperty().get() instanceof Destination.Machine;
    }

    /** The chosen place, or else the first drive, or else the folder. */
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
        } else if (succeeded(model.savedProperty().get()) || succeeded(model.ejectedProperty().get())
                || !model.heldProperty().get().isEmpty()) {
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
        Label heading = heading("");
        watch(() -> heading.setText(toMachine() ? "What is sent" : "What is saved"), model.destinationProperty());
        return new VBox(6, heading, summary);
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
        places.getChildren().addAll(heading(model.canSend() ? "Where to save or send" : "Where to save"), noDrive,
                driveChoices, machineChoice, folderChoice, folderPath, choose);
        if (model.canSend()) {
            watch(this::showMachine, model.rememberedProperty());
        } else {
            places.getChildren().remove(machineChoice);
        }
        watch(this::showDrives, model.drivesProperty());
        // The first list takes the focus along to its drive, when nobody moved it yet.
        InvalidationListener first = new InvalidationListener() {
            @Override
            public void invalidated(Observable drives) {
                drives.removeListener(this);
                if (folderChoice.isFocused() || machineChoice.getChildren().stream().anyMatch(Node::isFocused)) {
                    Platform.runLater(ExportDialog.this::focusPlace);
                }
            }
        };
        model.drivesProperty().addListener(first);
        detach.add(() -> model.drivesProperty().removeListener(first));
        watch(this::showChoice, model.destinationProperty());
        watch(() -> {
            // The machine that is chosen when there is no drive takes the focus along, when nobody moved it yet.
            if (toMachine() && folderChoice.isFocused()) {
                Platform.runLater(this::focusPlace);
            }
        }, model.destinationProperty());
        return places;
    }

    /** The remembered machine as a place to choose, or the way to find one. */
    private void showMachine() {
        boolean focused = machineChoice.getChildren().stream().anyMatch(Node::isFocused);
        machineChoice.getChildren().forEach(child -> {
            if (child instanceof RadioButton old) {
                old.setToggleGroup(null);
            }
        });
        RememberedMachine machine = model.remembered();
        if (machine == null) {
            Button find = findButton();
            machineChoice.getChildren().setAll(find, hint("To send the design to your machine over your network."));
        } else {
            RadioButton choice = new RadioButton(MachineText.name(machine));
            choice.setMnemonicParsing(false);
            choice.setWrapText(true);
            choice.setToggleGroup(placeChoice);
            choice.setUserData(Destination.Machine.class);
            choice.setOnAction(_ -> {
                model.chooseMachine();
                showChoice();
            });
            String where = MachineText.where(machine);
            choice.setAccessibleText(choice.getText() + ". " + where);
            machineChoice.getChildren().setAll(choice, hint(where));
        }
        showChoice();
        if (focused) {
            machineChoice.getChildren().getFirst().requestFocus();
        }
    }

    /**
     * Opens "Find my machine" over this window, and then takes the machine that was picked there, if one was. Does nothing while a save
     * or a send runs, like the button that leads here.
     */
    void findMachine() {
        if (model.busyProperty().get()) {
            return;
        }
        model.lookForMachine(() -> {
            MachineFinding.Closed closed = findMachine.apply(getDialogPane().getScene().getWindow());
            // Enter may still be held from picking the machine, and must not go on to press "Send".
            enter.carriedOver(closed.enterDown());
            return closed.picked();
        });
        // The button that led here may be gone, and the focus must not end up on "Send" by itself.
        if (toMachine() && placeChoice.getSelectedToggle() instanceof RadioButton chosen) {
            chosen.requestFocus();
        }
    }

    private Button findButton() {
        Button find = new Button("Find my machine…");
        find.setOnAction(_ -> findMachine());
        return find;
    }

    private Node formatPart() {
        ToggleGroup group = new ToggleGroup();
        VBox choices = new VBox(6);
        Label fixed = hint(MachineText.KIND);
        VBox part = new VBox(6, heading("Kind of file"), choices, fixed);
        showWhen(choices, Bindings.createBooleanBinding(() -> !toMachine(), model.destinationProperty()));
        showWhen(fixed, Bindings.createBooleanBinding(this::toMachine, model.destinationProperty()));
        for (Format format : Format.values()) {
            RadioButton choice = new RadioButton(format.title());
            choice.setWrapText(true);
            choice.setToggleGroup(group);
            choice.setSelected(format == model.formatProperty().get());
            choice.setOnAction(_ -> model.formatProperty().set(format));
            choices.getChildren().add(choice);
        }
        return part;
    }

    private Node namePart() {
        TextField name = new TextField(model.nameProperty().get());
        name.setAccessibleText("File name, without its ending");
        name.textProperty().bindBidirectional(model.nameProperty());
        detach.add(() -> name.textProperty().unbindBidirectional(model.nameProperty()));
        Label result = hint("");
        InvalidationListener show = _ -> result.setText(toMachine()
                ? MachineText.fileName(model.fileNameProperty().get())
                : "The machine will see: " + model.fileNameProperty().get());
        model.fileNameProperty().addListener(show);
        model.destinationProperty().addListener(show);
        detach.add(() -> {
            model.fileNameProperty().removeListener(show);
            model.destinationProperty().removeListener(show);
        });
        show.invalidated(model.fileNameProperty());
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
        Label blocked = new Label();
        watch(() -> blocked.setText("This layout has an error, so it can't be " + (toMachine() ? "sent" : "saved")
                + ". See Checks above."), model.destinationProperty());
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
        watch(() -> progress.setProgress(model.progressProperty().get()), model.progressProperty());
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setAccessibleText("Working");
        Label stepTitle = new Label();
        stepTitle.getStyleClass().add("outcome-kind");
        Label stepMessage = new Label();
        stepMessage.setWrapText(true);
        stepMessage.setMinHeight(Region.USE_PREF_SIZE);
        stop = new Button("Stop");
        stop.setOnAction(_ -> model.cancel());
        stop.setAccessibleText("Stop, before the design is sent");
        watch(() -> {
            boolean can = model.cancellableProperty().get();
            // Before the button hides, which would hand its focus to whatever comes next.
            if (!can && stop.isFocused()) {
                stepMessage.requestFocus();
            }
            stop.setVisible(can);
            stop.setManaged(can);
            if (can) {
                // Later, when the other buttons have handed their focus on.
                Platform.runLater(stop::requestFocus);
            }
        }, model.cancellableProperty());
        VBox step = new VBox(4, stepTitle, stepMessage, progress, stop);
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

    /** How a send ended. */
    private Node sentPart() {
        Label kind = new Label();
        kind.getStyleClass().add("outcome-kind");
        Label message = new Label();
        message.setMnemonicParsing(false);
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        Button find = findButton();
        VBox box = new VBox(8, kind, message, find);
        box.getStyleClass().add("export-box");
        box.setMinHeight(Region.USE_PREF_SIZE);
        ObservableValue<Sent> result = model.sentProperty();
        showWhen(box, Bindings.createBooleanBinding(
                () -> result.getValue() != null && !model.busyProperty().get(), result, model.busyProperty()));
        watch(() -> {
            Sent sent = result.getValue();
            if (sent == null) {
                return;
            }
            box.getStyleClass().removeAll("success", "failure", "question");
            box.getStyleClass().add(switch (sent.kind()) {
                case ACCEPTED -> "success";
                case NOT_SENT -> "failure";
                case UNCERTAIN -> "question";
            });
            kind.setText(sent.kind().title());
            message.setText(sent.message());
            find.setVisible(sent.searchAgain());
            find.setManaged(sent.searchAgain());
            announce(message, kind.getText() + ": " + sent.message());
        }, result);
        return box;
    }

    /** Why "Send" is off for a design that is or may be on the machine, and the way to send it all the same. */
    private Node heldPart() {
        Label why = new Label();
        why.setMnemonicParsing(false);
        why.setWrapText(true);
        why.setMinHeight(Region.USE_PREF_SIZE);
        Button again = new Button("Let me send it again");
        again.setOnAction(_ -> {
            model.allowSendingAgain();
            // Later, when "Send" is on again. A held Enter doesn't count a second time, so it takes a new press.
            Platform.runLater(() -> (save.isDisabled() ? close : save).requestFocus());
        });
        VBox box = new VBox(8, why, again);
        box.getStyleClass().addAll("export-box", "running");
        box.setMinHeight(Region.USE_PREF_SIZE);
        showWhen(box, model.heldProperty().isNotEmpty());
        watch(() -> {
            why.setText(model.heldProperty().get());
            again.setAccessibleText(again.getText() + ". " + why.getText());
        }, model.heldProperty());
        return box;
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
                SystemDialogs.of(getDialogPane().getScene().getWindow()).quit();
            }
        });
        VBox box = new VBox(8, kind, message, leave);
        box.getStyleClass().addAll("export-box", "failure");
        box.setMinHeight(Region.USE_PREF_SIZE);
        showWhen(box, model.stuckProperty());
        watch(() -> {
            if (model.stuckProperty().get()) {
                announce(message, kind.getText() + ". " + message.getText());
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
        box.setMinHeight(Region.USE_PREF_SIZE);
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
        if (selected instanceof Destination.Machine) {
            placeChoice.getToggles().stream()
                    .filter(toggle -> toggle.getUserData() == Destination.Machine.class)
                    .findFirst()
                    .ifPresent(placeChoice::selectToggle);
        } else if (selected instanceof Destination.Folder(Path path)) {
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
        Window over = getDialogPane().getScene().getWindow();
        File chosen = SystemDialogs.of(over).folder(chooser, over);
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
