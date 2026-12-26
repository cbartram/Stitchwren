// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import atlantafx.base.theme.CupertinoDark;
import atlantafx.base.theme.CupertinoLight;
import io.github.cbartram.stitchwren.app.drawlab.DrawLab;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.ui.MainWindow;
import io.github.cbartram.stitchwren.app.settings.SettingsFolder;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Application;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.stage.Stage;

/**
 * The JavaFX application. Command line arguments: a design file to open, {@code --smoke} to draw a design and exit,
 * and {@code --drawlab} or {@code --measure} for the drawing experiment.
 */
public final class StitchwrenApp extends Application {
    private final ExecutorService background = Executors.newVirtualThreadPerTaskExecutor();
    private final BooleanProperty dark = new SimpleBooleanProperty();
    private MainWindow window;

    @Override
    public void start(Stage stage) {
        List<String> arguments = getParameters().getRaw();
        if (arguments.contains("--measure") || arguments.contains("--drawlab")) {
            new DrawLab(stage, arguments.contains("--measure") ? DrawLab.Script.MEASURE : DrawLab.Script.NONE).show();
            return;
        }
        boolean smoke = arguments.contains("--smoke");
        followSystemTheme();
        DesignViewModel designs = new DesignViewModel(DesignFiles::read, background, Platform::runLater);
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        // A smoke run neither depends on what an earlier start left behind, nor changes it.
        SettingsStore settings = new SettingsStore(
                smoke ? Optional.empty() : Optional.of(SettingsFolder.current()));
        window = new MainWindow(stage, designs, machines, settings, dark, background);
        window.show();
        List<Path> files = files(arguments);
        if (smoke) {
            SmokeRun.start(window, designs, machines, files);
        } else {
            designs.open(files);
        }
    }

    @Override
    public void stop() {
        if (window != null) {
            try {
                window.saveSettings();
            } catch (IOException e) {
                System.getLogger(StitchwrenApp.class.getName())
                        .log(System.Logger.Level.WARNING, "The window size wasn't saved", e);
            }
        }
        background.shutdownNow();
    }

    private static List<Path> files(List<String> arguments) {
        List<Path> files = new ArrayList<>();
        for (String argument : arguments) {
            // A Mac can add arguments of its own, which all start with a dash.
            if (!argument.startsWith("-")) {
                try {
                    files.add(Path.of(argument));
                } catch (InvalidPathException e) {
                    System.getLogger(StitchwrenApp.class.getName())
                            .log(System.Logger.Level.WARNING, "Not a file name: " + argument, e);
                }
            }
        }
        return files;
    }

    private void followSystemTheme() {
        Platform.Preferences preferences = Platform.getPreferences();
        setDark(preferences.getColorScheme() == ColorScheme.DARK);
        preferences.colorSchemeProperty().addListener((_, _, scheme) -> setDark(scheme == ColorScheme.DARK));
    }

    private void setDark(boolean next) {
        Application.setUserAgentStylesheet(
                (next ? new CupertinoDark() : new CupertinoLight()).getUserAgentStylesheet());
        dark.set(next);
    }
}
