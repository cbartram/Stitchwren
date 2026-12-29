// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.arrange.Outlines;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel.ProjectOnDisk;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.RememberedMachines;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.window.WindowBounds;
import io.github.cbartram.stitchwren.app.window.WindowSettings;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.event.ActionEvent;
import javafx.geometry.Rectangle2D;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuBar;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * The window with its four areas: library, hoop, properties and timeline. It only puts them together. Each area
 * watches the view models itself.
 */
public final class MainWindow {
    private static final double WIDTH = 1200;
    private static final double HEIGHT = 800;
    private static final double MIN_WIDTH = 720;
    private static final double MIN_HEIGHT = 480;

    private final Stage stage;
    private final DesignViewModel designs;
    private final SettingsStore store;
    private final SidePanel library;
    private final SidePanel properties;
    private final HoopArea hoop;
    private final Exporter exporter;
    private final AddDesigns adding;
    private final ProjectActions projects;
    private WindowBounds lastBounds;
    private Path lastFolder;

    /**
     * @param store      what is kept between starts
     * @param dark       whether the system is in its dark theme
     * @param background runs what would block the window
     */
    public MainWindow(Stage stage, DesignViewModel designs, MachineViewModel machines, SettingsStore store,
                      ReadOnlyBooleanProperty dark, Executor background) {
        this(stage, designs, machines, store, dark, background, WIDTH, HEIGHT, SystemDialogs.REAL);
    }

    /** For a test, which lays the window out at a size of its own without showing it, and shows nothing else. */
    MainWindow(Stage stage, DesignViewModel designs, MachineViewModel machines, SettingsStore store,
               ReadOnlyBooleanProperty dark, Executor background, double width, double height,
               SystemDialogs dialogs) {
        stage.getProperties().put(SystemDialogs.class, dialogs);
        this.stage = stage;
        this.designs = designs;
        this.store = store;
        WindowSettings settings = WindowSettings.load(store);
        BorderPane content = new BorderPane();
        LibraryArea libraryArea = new LibraryArea(store, background, designs, this::chooseFile, this::revealLibrary);
        // The one place where the shapes of the designs come from.
        Outlines outlines = new Outlines(designs, background, Platform::runLater);
        hoop = new HoopArea(designs, machines, store, dark, outlines);
        PropertiesArea propertiesArea = new PropertiesArea(designs, machines, store, background, outlines);
        ArrangeViewModel arrange = propertiesArea.arrange();
        adding = new AddDesigns(stage, designs, arrange);
        libraryArea.onAdd(adding::add, designs.designProperty().isNotNull());
        library = new SidePanel(Side.LEFT, "library", libraryArea, settings.library().width(),
                settings.library().shown(), content.widthProperty());
        properties = new SidePanel(Side.RIGHT, "properties", propertiesArea,
                settings.properties().width(), settings.properties().shown(), content.widthProperty());
        content.setLeft(library);
        content.setCenter(hoop);
        content.setRight(properties);
        // A short window takes its height from the middle, so that the timeline stays whole.
        content.setMinHeight(0);
        Timeline timeline = new Timeline(designs, hoop.watch(), hoop.nextThreadElsewhereProperty());
        content.setBottom(timeline);

        // Everything that brings menu items of its own.
        RememberedMachines remembered = new RememberedMachines(store);
        MachineFinding finding = new MachineFinding(stage, machines, remembered, background);
        exporter = new Exporter(stage, designs, machines, remembered, finding, background);
        TemplatePrinting printing = new TemplatePrinting(stage, designs, machines, background);
        projects = new ProjectActions(stage, designs, store);
        List<MenuSource> menuSources = List.of(adding, projects, exporter, printing, finding, libraryArea, hoop,
                timeline);
        Button saveOrSend = exporter.button();
        // The words about a saved project wrap, and never squeeze the button.
        saveOrSend.setMinWidth(Region.USE_PREF_SIZE);
        HBox toolBar = new HBox(12, saveOrSend, adding.button(), projects.status());
        toolBar.getStyleClass().add("tool-bar-row");
        BorderPane root = new BorderPane(content);
        MenuBar menus = MainMenu.create(stage, this::chooseFile, this::close, this::quit,
                EditMenu.create(stage, designs, arrange), library.shownProperty(), properties.shownProperty(), machines,
                menuSources);
        MainMenu.beforeEach(menus.getMenus(), this::takeTyped);
        root.setTop(new VBox(menus,
                toolBar,
                new NoticeBar(designs, root.heightProperty())));
        FileDrops drops = new FileDrops(designs, arrange, hoop);
        Scene scene = new Scene(new StackPane(root, drops.overlay()), width, height);
        scene.getStylesheets().add(MainWindow.class.getResource("main-window.css").toExternalForm());
        drops.accept(scene);
        // Every button, also one that takes no focus, acts on what the person sees in a number field.
        scene.addEventFilter(ActionEvent.ACTION, _ -> takeTyped());
        // Closing the window, and Quit in the app menu of a Mac.
        stage.setOnCloseRequest(event -> {
            takeTyped();
            if (!mayLeave()) {
                event.consume();
            }
        });
        stage.setScene(scene);
        stage.setMinWidth(MIN_WIDTH);
        stage.setMinHeight(MIN_HEIGHT);
        stage.setTitle("Stitchwren");
        designs.designProperty().addListener(_ -> title());
        designs.projectProperty().addListener(_ -> title());
        designs.nameProperty().addListener((_, _, _) -> title());
        designs.unsavedProperty().addListener((_, _, _) -> title());
        place(settings);
    }

    /**
     * Asks before unsaved changes are lost, when another design opens or the app closes. A run without a person at it
     * leaves this out.
     */
    public void askBeforeDiscarding() {
        designs.askBeforeDiscarding(unsaved -> DiscardQuestion.ask(stage, unsaved, projects::saveAndWait));
    }

    /** Named after the project file when there is one, and else after the design that was opened. */
    private void title() {
        designs.design().ifPresent(design -> {
            ProjectOnDisk project = designs.projectProperty().get();
            String name = project == null ? designs.name() : String.valueOf(project.file().getFileName());
            boolean mac = System.getProperty("os.name").startsWith("Mac");
            stage.setTitle(windowTitle(name, designs.unsavedProperty().get(), mac));
        });
    }

    /**
     * The title, marked when something would be lost: a star in front on Windows, the word on a Mac. The dot in the
     * red button of a Mac window can't be set from JavaFX.
     */
    static String windowTitle(String name, boolean unsaved, boolean mac) {
        if (!unsaved) {
            return name + " (Stitchwren)";
        }
        return mac ? name + ", edited (Stitchwren)" : "*" + name + " (Stitchwren)";
    }

    private void takeTyped() {
        NumberField.takeTyped(stage.getScene());
    }

    private boolean mayLeave() {
        return projects.mayLeave() && exporter.mayLeave();
    }

    private void close() {
        if (mayLeave()) {
            stage.close();
        }
    }

    private void quit() {
        if (mayLeave()) {
            SystemDialogs.of(stage).quit();
        }
    }

    private void revealLibrary() {
        library.shownProperty().set(true);
    }

    public void show() {
        stage.show();
    }

    /** The plan in the picture on screen, or null when it shows no design. */
    public ReadOnlyObjectProperty<StitchPlan> drawnPlanProperty() {
        return hoop.drawnPlanProperty();
    }

    /**
     * Moves the hoop canvas and the handle of the timeline by themselves for under a minute, and passes on how long
     * the frames took.
     */
    public void measureDrawing(Consumer<List<String>> done) {
        new DrawingMeasurement(hoop, results -> new WatchMeasurement(hoop, results, done).start()).start();
    }

    /** Whether the person closed the app although a save didn't end. */
    public boolean abandoned() {
        return exporter.abandoned() || projects.abandoned();
    }

    /** Waits until a file that is being saved is complete. */
    public void awaitSaves() {
        exporter.awaitSaves();
        projects.awaitSaves();
    }

    /** Remembers the window for the next start. */
    public void saveSettings() throws IOException {
        hoop.saveSettings(store);
        new WindowSettings(Optional.ofNullable(lastBounds), stage.isMaximized(),
                new WindowSettings.Side(library.wantedWidth(), library.shownProperty().get()),
                new WindowSettings.Side(properties.wantedWidth(), properties.shownProperty().get())).save(store);
    }

    private void place(WindowSettings settings) {
        settings.bounds().ifPresent(saved -> {
            List<WindowBounds> screens = new ArrayList<>();
            screens.add(bounds(Screen.getPrimary().getVisualBounds()));
            Screen.getScreens().forEach(screen -> screens.add(bounds(screen.getVisualBounds())));
            WindowBounds window = saved.atLeast(MIN_WIDTH, MIN_HEIGHT).onto(screens);
            stage.setMinWidth(Math.min(MIN_WIDTH, window.width()));
            stage.setMinHeight(Math.min(MIN_HEIGHT, window.height()));
            stage.setX(window.x());
            stage.setY(window.y());
            stage.setWidth(window.width());
            stage.setHeight(window.height());
            lastBounds = window;
        });
        stage.setMaximized(settings.maximized());
        stage.xProperty().addListener(_ -> rememberBounds());
        stage.yProperty().addListener(_ -> rememberBounds());
        stage.widthProperty().addListener(_ -> rememberBounds());
        stage.heightProperty().addListener(_ -> rememberBounds());
    }

    /** Waits a moment, because the window moves before it says that it is maximized. */
    private void rememberBounds() {
        Platform.runLater(() -> {
            if (stage.isShowing() && !stage.isMaximized() && !stage.isIconified() && !stage.isFullScreen()) {
                lastBounds = new WindowBounds(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
            }
        });
    }

    private static WindowBounds bounds(Rectangle2D screen) {
        return new WindowBounds(screen.getMinX(), screen.getMinY(), screen.getWidth(), screen.getHeight());
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open a design or a project");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Designs and projects", "*.pes", "*.dst", "*.PES", "*.DST",
                        "*." + ProjectFiles.EXTENSION),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        if (lastFolder != null && lastFolder.toFile().isDirectory()) {
            chooser.setInitialDirectory(lastFolder.toFile());
        }
        File file = SystemDialogs.of(stage).open(chooser, stage);
        if (file != null) {
            lastFolder = file.toPath().getParent();
            designs.open(file.toPath());
        }
    }
}
