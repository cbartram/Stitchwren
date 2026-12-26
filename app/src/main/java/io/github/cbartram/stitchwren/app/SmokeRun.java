// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.ui.MainWindow;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Proves that a packaged app starts: it opens a design the way a person would, waits until it is on screen and exits.
 * The exit code is 1 when that doesn't happen. Without a file it makes a small design of its own.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SmokeRun {
    private static final Duration TIME_LIMIT = Duration.seconds(30);

    static void start(MainWindow window, DesignViewModel designs, MachineViewModel machines, List<Path> files) {
        PauseTransition limit = new PauseTransition(TIME_LIMIT);
        limit.setOnFinished(_ -> fail("No design was on screen in time"));
        limit.play();
        window.drawnPlanProperty().addListener((_, _, plan) -> {
            if (plan != null && plan == designs.planProperty().get()) {
                System.out.println("Drew " + plan.stitchCount() + " stitches.");
                limit.stop();
                Platform.exit();
            }
        });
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
            Path folder = Files.createTempDirectory("stitchwren-smoke");
            Path file = folder.resolve("smoke.pes");
            DesignFiles.write(file, sample(), new PesCodec(), "smoke", machines.machine());
            // Deletion at exit goes from the last registered to the first, so the file goes before its folder.
            folder.toFile().deleteOnExit();
            file.toFile().deleteOnExit();
            designs.open(file);
        } catch (IOException e) {
            fail("The sample design wasn't written: " + e);
        }
    }

    /** Two filled squares side by side. */
    static StitchPlan sample() {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int color = 0; color < 2; color++) {
            double left = -22 + 24 * color;
            List<Command> commands = new ArrayList<>();
            commands.add(new Command.Jump(new Point(left, -10)));
            for (int row = 0; row <= 40; row++) {
                double y = -10 + 0.5 * row;
                for (int step = 0; step <= 5; step++) {
                    commands.add(new Command.Stitch(new Point(left + 4 * (row % 2 == 0 ? step : 5 - step), y)));
                }
            }
            blocks.add(new StitchBlock(PecPalette.threads().get(4 + 16 * color), commands));
        }
        return new StitchPlan(blocks);
    }

    private static void fail(String reason) {
        System.err.println(reason);
        System.exit(1);
    }
}
