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
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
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
 *
 * <p>It then starts AWT beside JavaFX, as the first print does, and lets each wait for the other once. No printer is
 * looked for. The run ends without {@link System#exit}, so a thread that stays shows up as a run that doesn't end,
 * until the watchdog prints all stacks.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SmokeRun {
    private static final Duration TIME_LIMIT = Duration.seconds(30);
    /** The whole run, to its very end. */
    private static final java.time.Duration WATCHDOG = java.time.Duration.ofSeconds(60);

    static void start(MainWindow window, DesignViewModel designs, MachineViewModel machines, List<Path> files) {
        watch();
        PauseTransition limit = new PauseTransition(TIME_LIMIT);
        limit.setOnFinished(_ -> fail("No design was on screen in time"));
        limit.play();
        window.drawnPlanProperty().addListener((_, _, plan) -> {
            if (plan != null && plan == designs.planProperty().get()) {
                System.out.println("Drew " + plan.stitchCount() + " stitches.");
                limit.stop();
                // Not from inside the drawing, where no event loop can be entered.
                Platform.runLater(SmokeRun::startAwtAndExit);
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

    /** Ends the program when it is still there after a while, and says what every thread is doing. */
    private static void watch() {
        Thread.ofPlatform().daemon(true).name("smoke-watchdog").start(() -> {
            try {
                Thread.sleep(WATCHDOG);
            } catch (InterruptedException e) {
                return;
            }
            System.err.println("The app didn't end in time.");
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                System.err.println(thread);
                for (StackTraceElement line : stack) {
                    System.err.println("    at " + line);
                }
            });
            Runtime.getRuntime().halt(1);
        });
    }

    /**
     * Starts AWT on the JavaFX thread, then waits in a nested event loop of JavaFX, as printing does, while another
     * thread waits for the event thread of AWT.
     */
    private static void startAwtAndExit() {
        if (GraphicsEnvironment.isHeadless()) {
            fail("AWT is headless, so the print dialog of the system would never show");
        }
        String toolkit = Toolkit.getDefaultToolkit().getClass().getName();
        if (System.getProperty("os.name").startsWith("Mac") && !toolkit.endsWith(".LWCToolkit")) {
            fail("Unexpected AWT toolkit " + toolkit);
        }
        Object loop = new Object();
        Thread.ofPlatform().daemon(true).name("smoke-awt").start(() -> {
            try {
                EventQueue.invokeAndWait(() -> {
                });
                Platform.runLater(() -> Platform.exitNestedEventLoop(loop, null));
            } catch (InterruptedException | InvocationTargetException e) {
                fail("The event thread of AWT didn't answer: " + e);
            }
        });
        Platform.enterNestedEventLoop(loop);
        System.out.println("AWT answered beside JavaFX (" + toolkit + ").");
        Platform.exit();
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
