// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import io.github.cbartram.stitchwren.app.hoop.MeasureDesign;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.ui.MainWindow;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.stage.Stage;
import javafx.util.Duration;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Measures how fast the hoop canvas draws: it opens a design with as many stitches as the machine takes, moves it
 * around, first in a window of a fixed size and then maximized, prints the frame times and exits. Each time it also
 * drags the design with a copy beside it, drags the handle of the timeline and plays the design. A design file named
 * on the command line is measured instead.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class MeasureRun {
    private static final double WIDTH = 1400;
    private static final double HEIGHT = 900;

    static void start(Stage stage, MainWindow window, DesignViewModel designs, MachineViewModel machines,
                      List<Path> files) {
        stage.setWidth(WIDTH);
        stage.setHeight(HEIGHT);
        System.out.println("Java " + System.getProperty("java.version") + ", JavaFX "
                + System.getProperty("javafx.version") + ", " + System.getProperty("os.name") + " "
                + System.getProperty("os.arch") + ", " + Runtime.getRuntime().availableProcessors() + " processors");
        ChangeListener<StitchPlan> onDrawn = new ChangeListener<>() {
            @Override
            public void changed(ObservableValue<? extends StitchPlan> property, StitchPlan before,
                                StitchPlan plan) {
                if (plan == null || plan != designs.planProperty().get()) {
                    return;
                }
                window.drawnPlanProperty().removeListener(this);
                System.out.println(plan.stitchCount() + " stitches");
                // Not from within the painting that set the property.
                Platform.runLater(() -> window.measureDrawing(results -> {
                    print("Window of 1400 x 900", results);
                    measureMaximized(stage, window);
                }));
            }
        };
        window.drawnPlanProperty().addListener(onDrawn);
        designs.problemProperty().addListener((_, _, problem) -> {
            if (problem != null) {
                fail(problem.title() + ". " + problem.detail());
            }
        });
        if (!files.isEmpty()) {
            designs.open(files);
            return;
        }
        try {
            Path folder = Files.createTempDirectory("stitchwren-measure");
            Path file = folder.resolve("measure.pes");
            DesignFiles.write(file, MeasureDesign.create(machines.machine().maxStitches()), new PesCodec(), "measure",
                    machines.machine());
            // Deletion at exit goes from the last registered to the first, so the file goes before its folder.
            folder.toFile().deleteOnExit();
            file.toFile().deleteOnExit();
            designs.open(file);
        } catch (IOException e) {
            fail("The design to measure wasn't written: " + e);
        }
    }

    private static void measureMaximized(Stage stage, MainWindow window) {
        stage.setMaximized(true);
        PauseTransition resized = new PauseTransition(Duration.seconds(1));
        resized.setOnFinished(_ -> window.measureDrawing(results -> {
            print("Maximized window", results);
            Platform.exit();
        }));
        resized.play();
    }

    private static void print(String title, List<String> results) {
        System.out.println(title);
        results.forEach(line -> System.out.println("  " + line));
        System.out.flush();
    }

    private static void fail(String reason) {
        System.err.println(reason);
        System.exit(1);
    }
}
