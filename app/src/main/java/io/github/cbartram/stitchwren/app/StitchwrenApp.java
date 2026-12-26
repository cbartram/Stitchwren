// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import io.github.cbartram.stitchwren.app.drawlab.DrawLab;
import java.util.List;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * The JavaFX application. For now it opens the drawing experiment.
 */
public final class StitchwrenApp extends Application {
    @Override
    public void start(Stage stage) {
        List<String> arguments = getParameters().getRaw();
        DrawLab.Script script = arguments.contains("--measure") ? DrawLab.Script.MEASURE
                : arguments.contains("--smoke") ? DrawLab.Script.SMOKE : DrawLab.Script.NONE;
        new DrawLab(stage, script).show();
    }
}
