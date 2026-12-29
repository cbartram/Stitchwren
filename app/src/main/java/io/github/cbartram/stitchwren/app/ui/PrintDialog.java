// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.print.PageItem;
import io.github.cbartram.stitchwren.app.print.PageSize;
import io.github.cbartram.stitchwren.app.print.PaperSize;
import io.github.cbartram.stitchwren.app.print.PrintDevice;
import io.github.cbartram.stitchwren.app.print.PrintViewModel;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;
import javafx.stage.Screen;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

/**
 * The dialog "Print a template": the page as it will look, the paper, the colors, and the way to the print dialog of
 * the system. Nothing in it scrolls.
 */
final class PrintDialog extends Dialog<Void> {
    private static final double PREVIEW_HEIGHT = 520;
    private static final double LEAST_PREVIEW_HEIGHT = 260;
    /** What the title, the buttons, the page numbers and a little air take of the screen. */
    private static final double AROUND = 220;

    private final PrintViewModel model;
    private final PrintDevice device;
    private final HeldEnter enter = new HeldEnter();
    private final List<Runnable> detach = new ArrayList<>();
    private final StackPane preview = new StackPane();
    private final Label pageNumber = new Label();
    private final Button previous = new Button("Previous page");
    private final Button next = new Button("Next page");
    private final Button print;
    private final double previewHeight;
    private WritableImage picture;
    private BufferedImage drawn;
    private int shownPage;
    /** Set when Enter pressed "Print…" and is still down. */
    private boolean printOnRelease;

    PrintDialog(Window owner, PrintViewModel model, PrintDevice device) {
        this.model = model;
        this.device = device;
        initOwner(owner);
        setTitle("Print a template");
        Screen screen = owner == null ? Screen.getPrimary() : Screen
                .getScreensForRectangle(owner.getX(), owner.getY(), owner.getWidth(), owner.getHeight())
                .stream()
                .findFirst()
                .orElse(Screen.getPrimary());
        previewHeight = Math.clamp(screen.getVisualBounds().getHeight() - AROUND, LEAST_PREVIEW_HEIGHT,
                PREVIEW_HEIGHT);

        ButtonType printType = new ButtonType("Print…", ButtonBar.ButtonData.OK_DONE);
        ButtonType closeType = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().setAll(printType, closeType);
        print = (Button) getDialogPane().lookupButton(printType);
        print.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            pressPrint();
        });
        print.disableProperty().bind(model.canPrintProperty().not());
        guardKeys();
        // While the pages are on their way, the dialog stays.
        setOnCloseRequest(event -> {
            if (model.busyProperty().get()) {
                event.consume();
            }
        });
        getDialogPane().getScene().getWindow().addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (model.busyProperty().get()) {
                event.consume();
            }
        });
        setResultConverter(_ -> null);

        previous.setOnAction(_ -> turn(-1));
        next.setOnAction(_ -> turn(1));
        HBox pages = new HBox(8, previous, pageNumber, next);
        pages.setAlignment(Pos.CENTER);
        double widest = previewHeight * PaperSize.LETTER.width() / PaperSize.LETTER.height();
        preview.setMinSize(widest, previewHeight);
        preview.setPrefSize(widest, previewHeight);
        preview.getStyleClass().add("page-preview");
        preview.setFocusTraversable(true);
        preview.setAccessibleRole(AccessibleRole.IMAGE_VIEW);

        Label message = hint("");
        message.getStyleClass().add("outcome-kind");
        Button close = (Button) getDialogPane().lookupButton(closeType);
        watch(() -> {
            String said = model.messageProperty().get();
            message.setText(said);
            message.setVisible(!said.isEmpty());
            message.setAccessibleText(said);
            message.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
            // A screen reader reads it with the button that has the focus.
            print.setAccessibleHelp(said);
            close.setAccessibleHelp(said);
        }, model.messageProperty());
        Label real = hint("Measure both rulers on the printed page before you use it. The layout is printed in its "
                + "real size. If the print dialog offers a scale, keep it at 100% and leave \"fit to page\" off.");
        VBox choices = new VBox(16, paperPart(), colorPart(), real, message);
        choices.setPrefWidth(260);
        choices.disableProperty().bind(model.busyProperty());

        HBox content = new HBox(20, new VBox(8, preview, pages), choices);
        getDialogPane().setContent(content);
        for (String sheet : List.of("main-window.css", "design-facts.css", "export.css")) {
            getDialogPane().getStylesheets().add(PrintDialog.class.getResource(sheet).toExternalForm());
        }
        watch(() -> {
            shownPage = 0;
            showPage();
        }, model.templateProperty());
        setOnShown(_ -> Platform.runLater(() -> print.requestFocus()));
    }

    /** Takes over an Enter that opened the dialog and may still be held, so that it presses nothing here. */
    void openedWithEnter(boolean held) {
        enter.carriedOver(held);
    }

    /** Stops watching the view model, which lives longer than the dialog. */
    void detach() {
        detach.forEach(Runnable::run);
        detach.clear();
        print.disableProperty().unbind();
    }

    /**
     * Enter that is still held would go on to the print dialog of the system and start printing there, so that dialog
     * only opens when the key is up.
     */
    private void pressPrint() {
        if (enter.isDown()) {
            printOnRelease = true;
        } else {
            model.print(device);
        }
    }

    private void guardKeys() {
        getDialogPane().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER) {
                return;
            }
            if (enter.pressed()) {
                event.consume();
            } else if (event.getTarget() instanceof RadioButton radio && !radio.isSelected()) {
                radio.fire();
                event.consume();
            } else if (event.getTarget() instanceof RadioButton) {
                print.fire();
                event.consume();
            }
        });
        getDialogPane().addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                enter.released();
                if (printOnRelease) {
                    printOnRelease = false;
                    Platform.runLater(() -> model.print(device));
                }
            }
        });
        // The release of a key is lost when another window takes over.
        getDialogPane().getScene().windowProperty().flatMap(Window::focusedProperty)
                .addListener((_, _, focused) -> {
                    if (Boolean.FALSE.equals(focused)) {
                        enter.released();
                        printOnRelease = false;
                    }
                });
    }

    private VBox paperPart() {
        ToggleGroup group = new ToggleGroup();
        VBox part = new VBox(6, heading("Paper"));
        for (PaperSize paper : PaperSize.values()) {
            RadioButton choice = new RadioButton(paper.title());
            choice.setToggleGroup(group);
            choice.setSelected(model.paperProperty().get() == paper);
            choice.setOnAction(_ -> model.paperProperty().set(paper));
            part.getChildren().add(choice);
        }
        return part;
    }

    private VBox colorPart() {
        ToggleGroup group = new ToggleGroup();
        RadioButton full = new RadioButton("Full color");
        RadioButton pale = new RadioButton("Pale, to save ink");
        full.setToggleGroup(group);
        pale.setToggleGroup(group);
        (model.paleProperty().get() ? pale : full).setSelected(true);
        full.setOnAction(_ -> model.paleProperty().set(false));
        pale.setOnAction(_ -> model.paleProperty().set(true));
        return new VBox(6, heading("Colors"), full, pale);
    }

    private void turn(int pages) {
        shownPage += pages;
        showPage();
    }

    /** Shows the chosen paper with the page on it, or an empty sheet while there is none. */
    private void showPage() {
        PrintViewModel.Template template = model.templateProperty().get();
        PaperSize paper = model.paperProperty().get();
        // The page of a picked printer can be another paper than the chosen one, or sideways.
        PageSize page = template == null ? paper.previewPage() : template.page();
        double margin = (paper.width() - paper.previewPage().width()) / 2;
        double sheetWidth = page.width() + 2 * margin;
        double sheetHeight = page.height() + 2 * margin;
        double scale = Math.min(previewHeight / sheetHeight, preview.getPrefWidth() / sheetWidth);
        Rectangle blank = new Rectangle(sheetWidth, sheetHeight, Color.WHITE);
        blank.setStroke(Color.GRAY);
        Group sheet = new Group(blank);
        int count = template == null ? 0 : template.pages().size();
        shownPage = Math.clamp(shownPage, 0, Math.max(0, count - 1));
        if (template != null) {
            if (drawn != template.picture()) {
                drawn = template.picture();
                picture = PageNodes.image(drawn);
            }
            Group printed = PageNodes.create(template.pages().get(shownPage), picture);
            printed.getTransforms().add(new Translate(margin, margin));
            sheet.getChildren().add(printed);
        }
        sheet.getTransforms().add(new Scale(scale, scale));
        preview.getChildren().setAll(new Group(sheet));
        pageNumber.setText(count > 1 ? "Page " + (shownPage + 1) + " of " + count + ", all are printed" : "");
        preview.setAccessibleText(count == 0 ? "Preview of the page. Nothing to show."
                : "Preview of the page. " + template.pages().get(shownPage).items().stream()
                        .filter(PageItem.Text.class::isInstance)
                        .map(item -> ((PageItem.Text) item).text())
                        .collect(Collectors.joining(". ")));
        for (Button button : List.of(previous, next)) {
            button.setVisible(count > 1);
        }
    }

    private void watch(Runnable show, Observable value) {
        InvalidationListener listener = _ -> show.run();
        value.addListener(listener);
        detach.add(() -> value.removeListener(listener));
        show.run();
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
}
