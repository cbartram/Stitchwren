// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.library.CacheFolder;
import io.github.cbartram.stitchwren.app.library.FolderProblem;
import io.github.cbartram.stitchwren.app.library.LibraryViewModel;
import io.github.cbartram.stitchwren.app.library.SortOrder;
import io.github.cbartram.stitchwren.app.library.ThumbnailCache;
import io.github.cbartram.stitchwren.app.library.ThumbnailLoader;
import io.github.cbartram.stitchwren.app.library.Thumbnailer;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.beans.value.ObservableBooleanValue;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * The area on the left, where designs are chosen: the folders of the library and a grid of what is in them.
 */
final class LibraryArea extends VBox implements MenuSource {
    private static final double STATUS_HEIGHT = 32;
    /**
     * Below this height the area moves closer together, and what says how the folders are read and in what order goes
     * into the menu of the folders, so that the designs keep their room.
     */
    private static final double SHORT_AREA = 400;
    private static final PseudoClass SHORT = PseudoClass.getPseudoClass("short");
    private static final PseudoClass BROKEN = PseudoClass.getPseudoClass("broken");

    private final LibraryViewModel library;
    private final Runnable reveal;
    private final DesignGrid grid;
    /** Opens the folders of the library, so that they take one row however many there are. */
    private final MenuButton folders = new MenuButton();
    /** Says how many folders can't be read, and opens the reasons. */
    private final Button folderProblems = new Button();
    private final MenuItem showProblems = new MenuItem();
    private final MenuItem scanItem = new MenuItem();
    private final Menu orderItems = new Menu("Order of the designs");
    private boolean compact;
    private final Button add = new Button("Add folder…");
    private final TextField search = new TextField();
    private final Label status = new Label();
    private final Button scanButton = new Button();
    private final Label hint = new Label();
    private final ChoiceBox<SortOrder> order = new ChoiceBox<>();
    private final HBox statusRow;
    /** A refresh that takes longer than this shows that it is running. */
    private final PauseTransition slow = new PauseTransition(Duration.seconds(1));

    /**
     * @param store      keeps the folders between starts
     * @param background runs the scans and the drawing of thumbnails
     * @param reveal     shows this area when it is hidden
     */
    LibraryArea(SettingsStore store, Executor background, DesignViewModel opened, Runnable openFile,
                Runnable reveal) {
        this.library = new LibraryViewModel(store, background, Platform::runLater);
        ThumbnailLoader thumbnails = new ThumbnailLoader(new Thumbnailer(DesignFiles::read),
                new ThumbnailCache(CacheFolder.current(), ThumbnailCache.MAX_BYTES), background, Platform::runLater,
                // One processor stays free for the window.
                Math.clamp(Runtime.getRuntime().availableProcessors() - 1, 1, 4));
        this.reveal = reveal;
        getStylesheets().add(LibraryArea.class.getResource("library.css").toExternalForm());
        getStyleClass().addAll("area", "library");
        Label title = new Label("Library");
        title.getStyleClass().add("area-title");
        // Side by side, so that a small window still has room for the designs.
        Button openButton = new Button("Open…");
        openButton.setAccessibleText("Open a design");
        openButton.setTooltip(new Tooltip("Open a design"));
        openButton.setOnAction(_ -> openFile.run());
        add.setAccessibleText("Add a folder to the library");
        add.setTooltip(new Tooltip("Add a folder to the library"));
        add.setOnAction(_ -> chooseFolder());
        HBox buttons = new HBox(openButton, add);
        buttons.getStyleClass().add("library-buttons");
        for (Button button : List.of(openButton, add)) {
            button.getStyleClass().add("small");
            button.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(button, Priority.ALWAYS);
        }

        folders.setMaxWidth(Double.MAX_VALUE);
        folders.setMinWidth(0);
        folders.setMnemonicParsing(false);
        folders.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        folderProblems.getStyleClass().add("folder-problem");
        folderProblems.setWrapText(true);
        folderProblems.setMaxWidth(Double.MAX_VALUE);
        folderProblems.setMinHeight(USE_PREF_SIZE);
        folderProblems.setOnAction(_ -> showProblems());
        showProblems.setOnAction(_ -> showProblems());
        ToggleGroup orders = new ToggleGroup();
        for (SortOrder value : SortOrder.values()) {
            RadioMenuItem item = new RadioMenuItem(value.title());
            item.setToggleGroup(orders);
            item.setSelected(value == library.orderProperty().get());
            item.setOnAction(_ -> library.orderProperty().set(value));
            library.orderProperty().addListener((_, _, next) -> item.setSelected(value == next));
            orderItems.getItems().add(item);
        }

        search.setPromptText("Search by name");
        search.setAccessibleText("Search the library by name");
        search.textProperty().bindBidirectional(library.searchProperty());

        order.getItems().setAll(SortOrder.values());
        order.setConverter(new StringConverter<>() {
            @Override
            public String toString(SortOrder value) {
                return value == null ? "" : value.title();
            }

            @Override
            public SortOrder fromString(String text) {
                return null;
            }
        });
        order.valueProperty().bindBidirectional(library.orderProperty());
        order.setAccessibleText("Order of the designs");
        order.setMaxWidth(Double.MAX_VALUE);

        status.getStyleClass().add("hint");
        status.setWrapText(true);
        status.setMinWidth(0);
        HBox.setHgrow(status, Priority.ALWAYS);
        scanButton.getStyleClass().add("small");
        scanButton.setMinWidth(USE_PREF_SIZE);
        status.setMinHeight(USE_PREF_SIZE);
        // As high as with its button, so that the designs below don't move when the button comes and goes.
        Region asHighAsAButton = new Region();
        asHighAsAButton.setMinHeight(STATUS_HEIGHT);
        statusRow = new HBox(status, scanButton, asHighAsAButton);
        statusRow.getStyleClass().add("status-row");
        statusRow.setMinHeight(USE_PREF_SIZE);

        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        hint.setMinHeight(USE_PREF_SIZE);

        grid = new DesignGrid(thumbnails, opened::open);
        VBox.setVgrow(grid, Priority.ALWAYS);
        // It gets what the rest leaves, and scrolls, also when that is less than a row.
        grid.setMinHeight(0);
        // It takes what is left, and never asks the rest to shrink for it.
        grid.setPrefHeight(0);
        search.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                search.clear();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.ENTER && !event.isShortcutDown()) {
                grid.requestFocus();
                event.consume();
            }
        });
        heightProperty().addListener((_, _, height) -> {
            boolean small = height.doubleValue() < SHORT_AREA;
            if (small != compact) {
                compact = small;
                title.setVisible(!small);
                title.setManaged(!small);
                pseudoClassStateChanged(SHORT, small);
                // Later, because the area is being laid out.
                Platform.runLater(() -> listFolders(grid));
            }
        });
        getChildren().addAll(title, buttons, folders, folderProblems, search, order, statusRow, hint, grid);
        for (var control : List.of(folders, folderProblems, search, order, statusRow, grid)) {
            control.managedProperty().bind(control.visibleProperty());
        }

        library.designsProperty().addListener((_, _, designs) -> grid.show(designs));
        library.designsProperty().addListener(_ -> describe(grid));
        library.totalProperty().addListener(_ -> describe(grid));
        slow.setOnFinished(_ -> describe(grid));
        library.scanProperty().addListener((_, _, scan) -> {
            if (scan == LibraryViewModel.Scan.REFRESHING) {
                slow.playFromStart();
            } else {
                slow.stop();
            }
            describe(grid);
        });
        library.foldersProperty().addListener(_ -> listFolders(grid));
        library.problemsProperty().addListener(_ -> listFolders(grid));
        sceneProperty().flatMap(scene -> scene.windowProperty()).flatMap(window -> window.outputScaleXProperty())
                .addListener(_ -> grid.redraw());
        // Files may have changed while another program was in front.
        sceneProperty().flatMap(scene -> scene.windowProperty()).flatMap(window -> window.focusedProperty())
                .addListener((_, _, focused) -> {
                    if (focused != null && focused) {
                        library.refresh();
                        grid.retry();
                    }
                });
        grid.show(library.designsProperty().get());
        listFolders(grid);
        library.restart();
    }

    /**
     * Gives the cards their own way to add a design, which only shows while one can be added.
     *
     * @param add adds the design of a file to what is open
     */
    void onAdd(Consumer<Path> add, ObservableBooleanValue possible) {
        grid.onAdd(add, possible);
    }

    @Override
    public List<MenuItem> fileItems() {
        return List.of(item("Add a folder to the library…", "Shortcut+Shift+O", this::chooseFolder));
    }

    @Override
    public List<MenuItem> viewItems() {
        return List.of(item("Search the library", "Shortcut+F", () -> {
            reveal.run();
            search.requestFocus();
            search.selectAll();
        }));
    }

    private static MenuItem item(String title, String shortcut, Runnable action) {
        MenuItem item = new MenuItem(title);
        item.setAccelerator(KeyCombination.valueOf(shortcut));
        item.setOnAction(_ -> action.run());
        return item;
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Add a folder to the library");
        File folder = SystemDialogs.of(getScene().getWindow()).folder(chooser, getScene().getWindow());
        if (folder != null) {
            library.add(folder.toPath());
        }
    }

    private void listFolders(DesignGrid grid) {
        List<Path> all = library.foldersProperty().get();
        folders.getItems().clear();
        int unreadable = library.problemsProperty().get().size();
        String problems = unreadable == 1 ? "1 folder can't be read" : unreadable + " folders can't be read";
        if (unreadable > 0) {
            showProblems.setText("Why " + problems + "…");
            folders.getItems().addAll(showProblems, new SeparatorMenuItem());
        }
        for (Path folder : all) {
            boolean broken = library.problemsProperty().get().stream()
                    .anyMatch(problem -> problem.folder().equals(folder));
            Menu menu = new Menu(broken ? shortName(folder) + " (can't be read)" : shortName(folder));
            menu.setMnemonicParsing(false);
            menu.getItems().add(words(folder.toString()));
            MenuItem remove = new MenuItem("Remove from the library (nothing is deleted)");
            remove.setOnAction(_ -> {
                // The button goes with the last folder, so the focus moves on to where the next one is added.
                if (library.foldersProperty().get().size() == 1) {
                    add.requestFocus();
                }
                library.remove(folder);
            });
            menu.getItems().add(remove);
            folders.getItems().add(menu);
        }
        if (compact) {
            folders.getItems().addAll(new SeparatorMenuItem(), orderItems, scanItem);
        }
        String text = all.size() == 1 ? shortName(all.getFirst()) : all.size() + " folders";
        // In a short window the button is also the line that says what is wrong.
        boolean says = compact && unreadable > 0;
        folders.setText(says ? problems : text);
        folders.setAccessibleText("Folders of the library: " + text + (unreadable > 0 ? ". " + problems : ""));
        folders.pseudoClassStateChanged(BROKEN, says);
        folderProblems.setText(problems + ". Show why…");
        describe(grid);
    }

    /** Shows the reasons in full, each of which the keyboard reaches. */
    private void showProblems() {
        Dialog<ButtonType> dialog = problemsDialog(library.problemsProperty().get());
        dialog.initOwner(getScene().getWindow());
        SystemDialogs.of(getScene().getWindow()).ask(dialog);
    }

    static Dialog<ButtonType> problemsDialog(List<FolderProblem> problems) {
        VBox list = new VBox(12);
        for (FolderProblem problem : problems) {
            Label reason = new Label(problem.folder() + "\n" + problem.message());
            reason.setWrapText(true);
            reason.setMinHeight(USE_PREF_SIZE);
            reason.setFocusTraversable(true);
            reason.setAccessibleText(problem.folder() + ": " + problem.message());
            reason.getStyleClass().add("folder-reason");
            list.getChildren().add(reason);
        }
        ScrollPane pane = new ScrollPane(list);
        ScrollAreas.keyboard(pane, "Folders that can't be read");
        ScrollAreas.followFocus(pane);
        pane.setPrefViewportWidth(420);
        pane.setPrefViewportHeight(240);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Folders that can't be read");
        dialog.setResizable(true);
        dialog.getDialogPane().getStylesheets().add(LibraryArea.class.getResource("library.css").toExternalForm());
        dialog.getDialogPane().setContent(pane);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        return dialog;
    }

    private static String shortName(Path folder) {
        return folder.getFileName() == null ? folder.toString() : folder.getFileName().toString();
    }

    /** A line of a menu that only says something. */
    private static MenuItem words(String text) {
        MenuItem item = new MenuItem(text);
        item.setMnemonicParsing(false);
        item.setDisable(true);
        return item;
    }

    /**
     * How many designs and projects the library has.
     *
     * @param total    of both together
     * @param projects how many of them are projects
     * @param shown    how many the search leaves
     */
    static String counted(int total, int projects, int shown) {
        int designs = total - projects;
        String count = designs == 1 ? "1 design" : String.format(Locale.getDefault(), "%,d designs", designs);
        if (projects > 0) {
            String made = projects == 1 ? "1 project" : String.format(Locale.getDefault(), "%,d projects", projects);
            count = designs == 0 ? made : count + ", " + made;
        }
        return shown == total ? count : String.format(Locale.getDefault(), "%,d shown of %s", shown, count);
    }

    private void describe(DesignGrid grid) {
        boolean empty = library.foldersProperty().get().isEmpty();
        int total = library.totalProperty().get();
        int shown = library.designsProperty().get().size();
        String count = counted(total, library.projectsProperty().get(), shown);
        LibraryViewModel.Scan scan = library.scanProperty().get();
        if (scan == LibraryViewModel.Scan.REFRESHING) {
            // A short refresh that finds nothing looks like no refresh at all.
            scan = slow.getStatus() == Animation.Status.RUNNING
                    ? LibraryViewModel.Scan.DONE : LibraryViewModel.Scan.RUNNING;
        }
        String text = switch (scan) {
            case RUNNING, REFRESHING -> "Scanning… " + count;
            case STOPPED -> "Stopped at " + count;
            case DONE -> count;
        };
        status.setText(text);
        boolean running = scan == LibraryViewModel.Scan.RUNNING;
        scanButton.setText(running ? "Stop" : "Scan again");
        scanButton.setOnAction(_ -> {
            if (running) {
                library.stop();
            } else {
                library.restart();
                grid.retry();
            }
        });
        scanItem.setText(scanButton.getText());
        scanItem.setOnAction(scanButton.getOnAction());
        scanButton.setVisible(scan != LibraryViewModel.Scan.DONE);
        scanButton.setManaged(scanButton.isVisible());
        folders.setVisible(!empty);
        folderProblems.setVisible(!empty && !compact && !library.problemsProperty().get().isEmpty());
        search.setVisible(!empty);
        order.setVisible(!empty && !compact);
        statusRow.setVisible(!empty && !compact);
        grid.setVisible(!empty);
        hint.setText(empty
                ? "Add a folder to see its designs as pictures. You can also drop a .pes, .dst or .stitchwren file on the window."
                : total == 0 && scan == LibraryViewModel.Scan.DONE && library.problemsProperty().get().isEmpty()
                        ? "There are no .pes, .dst or .stitchwren files here."
                : total > 0 && shown == 0 ? "No file name matches the search." : "");
        hint.setVisible(!hint.getText().isEmpty());
        hint.setManaged(hint.isVisible());
    }
}
