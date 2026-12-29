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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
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
    private static final double FOLDERS_HEIGHT = 140;
    private static final double STATUS_HEIGHT = 32;
    /** Below this height of the window the area leaves out its title and moves closer together. */
    private static final double SHORT_WINDOW = 600;
    private static final PseudoClass SHORT = PseudoClass.getPseudoClass("short");

    private final LibraryViewModel library;
    private final Runnable reveal;
    private final VBox folders = new VBox();
    // A scroll pane asks for the height of its content without a width, which counts every wrapped text as one line.
    private final ScrollPane folderPane = new ScrollPane(folders) {
        @Override
        public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override
        protected double computePrefHeight(double width) {
            double inner = width < 0 ? -1 : width - snappedLeftInset() - snappedRightInset();
            return snappedTopInset() + folders.prefHeight(inner) + snappedBottomInset();
        }
    };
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
        // A row of designs stays in view in a small window.
        sceneProperty().flatMap(Scene::heightProperty).addListener((_, _, height) -> {
            boolean small = height.doubleValue() < SHORT_WINDOW;
            title.setVisible(!small);
            title.setManaged(!small);
            pseudoClassStateChanged(SHORT, small);
        });
        // Side by side, so that a small window still has room for the designs.
        Button openButton = new Button("Open…");
        openButton.setAccessibleText("Open a design");
        openButton.setTooltip(new Tooltip("Open a design"));
        openButton.setOnAction(_ -> openFile.run());
        Button add = new Button("Add folder…");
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

        folderPane.setFitToWidth(true);
        folderPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        folderPane.setMaxHeight(FOLDERS_HEIGHT);
        // The skin of a scroll pane keeps a change of its content to itself, so the pane asks for its new height here.
        folders.needsLayoutProperty().addListener((_, _, needed) -> {
            if (needed) {
                folderPane.requestLayout();
            }
        });
        // Many folders give way to the designs in a small window.
        folderPane.setMinHeight(26);
        folderPane.getStyleClass().add("folders");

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

        DesignGrid grid = new DesignGrid(thumbnails, opened::open);
        VBox.setVgrow(grid, Priority.ALWAYS);
        // One row of cards stays in view; the list of folders gives way first.
        grid.setMinHeight(DesignTile.HEIGHT + 6);
        // It takes what is left, and never asks the rest to shrink for it.
        grid.setPrefHeight(0);
        search.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                search.clear();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.ENTER) {
                grid.requestFocus();
                event.consume();
            }
        });
        getChildren().addAll(title, buttons, folderPane, search, order, statusRow, hint, grid);
        for (var control : List.of(folderPane, search, order, statusRow, grid)) {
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
        File folder = chooser.showDialog(getScene().getWindow());
        if (folder != null) {
            library.add(folder.toPath());
        }
    }

    private void listFolders(DesignGrid grid) {
        folders.getChildren().clear();
        for (Path folder : library.foldersProperty().get()) {
            String shortName = folder.getFileName() == null ? folder.toString() : folder.getFileName().toString();
            Label name = new Label(shortName);
            name.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
            name.setTooltip(new Tooltip(folder.toString()));
            name.setMinWidth(0);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            Button remove = new Button("✕");
            remove.getStyleClass().addAll("small", "flat", "remove-folder");
            remove.setMinWidth(USE_PREF_SIZE);
            remove.setAccessibleText("Remove the folder " + shortName + " from the library");
            remove.setTooltip(new Tooltip("Remove from the library. Nothing is deleted."));
            remove.setOnAction(_ -> library.remove(folder));
            HBox row = new HBox(name, remove);
            row.getStyleClass().add("folder-row");
            folders.getChildren().add(row);
            for (FolderProblem problem : library.problemsProperty().get()) {
                if (problem.folder().equals(folder)) {
                    Label message = new Label(problem.message());
                    message.getStyleClass().add("folder-problem");
                    message.setWrapText(true);
                    message.setMinHeight(USE_PREF_SIZE);
                    folders.getChildren().add(message);
                }
            }
        }
        describe(grid);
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
        // Said here too, because a small window may have no room for the message under the folder.
        int unreadable = library.problemsProperty().get().size();
        if (unreadable > 0) {
            text += unreadable == 1 ? ". 1 folder can't be read." : ". " + unreadable + " folders can't be read.";
        }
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
        scanButton.setVisible(scan != LibraryViewModel.Scan.DONE);
        scanButton.setManaged(scanButton.isVisible());
        folderPane.setVisible(!empty);
        search.setVisible(!empty);
        order.setVisible(!empty);
        statusRow.setVisible(!empty);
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
