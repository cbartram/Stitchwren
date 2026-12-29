// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import atlantafx.base.theme.CupertinoLight;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import javafx.application.Application;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * The main window at a size, laid out but never shown, with a made up design in it.
 */
final class TestWindow {
    /** What a window of Windows keeps of its size for its title and borders. */
    private static final int BORDER_WIDTH = 16;
    private static final int TITLE_HEIGHT = 39;

    DesignViewModel designs;
    /** Stands for everything that would reach the screen. */
    final FakeDialogs dialogs = new FakeDialogs();
    private Scene scene;
    /** What the next design to open holds. */
    private StitchPlan next;
    private List<String> warnings = List.of();
    private Path file;

    private TestWindow() {
    }

    /** @param width of the window, of which the scene gets a little less */
    static TestWindow open(int width, int height, int parts, List<String> warnings) throws Exception {
        TestWindow window = empty(width, height, Optional.empty(), Runnable::run);
        if (parts > 0) {
            window.design(plan(parts), warnings);
        }
        return window;
    }

    /**
     * A window without a design.
     *
     * @param settings   where the settings of the window are, if it has any
     * @param background runs what the window would do beside itself
     */
    static TestWindow empty(int width, int height, Optional<Path> settings, Executor background) throws Exception {
        FxToolkit.start();
        TestWindow window = new TestWindow();
        window.file = Files.createTempFile("parts", ".pes");
        window.file.toFile().deleteOnExit();
        // The reader is made up, but an empty file is refused before it is asked.
        Files.writeString(window.file, "x");
        window.run(() -> {
            // The sizes of the app's own theme.
            Application.setUserAgentStylesheet(new CupertinoLight().getUserAgentStylesheet());
            window.designs = new DesignViewModel(_ -> new DecodedDesign(window.next, "", window.warnings),
                    Runnable::run, Runnable::run);
            Stage stage = new Stage();
            new MainWindow(stage, window.designs,
                    new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)),
                    new SettingsStore(settings), new SimpleBooleanProperty(false), background,
                    width - BORDER_WIDTH, height - TITLE_HEIGHT, window.dialogs);
            window.scene = stage.getScene();
        });
        window.layout();
        return window;
    }

    /** Opens another design. */
    void design(StitchPlan plan, List<String> read) throws Exception {
        next = plan;
        warnings = read;
        run(() -> designs.open(file));
        layout();
    }

    /** Adds a design this many times to the open one, from a file of this name. */
    void add(StitchPlan plan, String name, int times) throws Exception {
        Path folder = Files.createTempDirectory("added");
        folder.toFile().deleteOnExit();
        Path added = Files.writeString(folder.resolve(name), name);
        added.toFile().deleteOnExit();
        next = plan;
        run(() -> designs.add(Collections.nCopies(times, added)));
        layout();
    }

    /** Parts side by side in rows, each longer than the one before. */
    static StitchPlan plan(int parts) {
        return plan(parts, parts);
    }

    /** As {@link #plan(int)}, with this many threads that take turns. */
    static StitchPlan plan(int parts, int threads) {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int part = 0; part < parts; part++) {
            // Parts that share a thread lie well apart, so that they can be sewn one after the other.
            double left = threads == parts || parts > 20 ? -40 + 4 * (part % 20) : -40 + 16 * (part % 5);
            double top = threads == parts || parts > 20 ? -40 + 5 * (part / 20) : -40 + 16 * (part / 5);
            List<Command> commands = new ArrayList<>();
            commands.add(new Command.Jump(new Point(left, top)));
            for (int stitch = 0; stitch < 4 + part % 30; stitch++) {
                commands.add(new Command.Stitch(new Point(left + stitch % 2 * 3, top + 0.1 * stitch)));
            }
            int thread = part % threads;
            int rgb = thread * 0x2F4F6F & 0xFFFFFF;
            blocks.add(new StitchBlock(new ThreadColor(rgb, "Thread " + (thread + 1), "", ""), commands));
        }
        return new StitchPlan(blocks);
    }

    void run(Runnable work) throws Exception {
        FxToolkit.run(() -> {
            work.run();
            return null;
        });
    }

    /** Lets what was put off happen, and lays the window out again. */
    void layout() throws Exception {
        for (int pass = 0; pass < 4; pass++) {
            run(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.resize(scene.getWidth(), scene.getHeight());
                root.layout();
            });
        }
    }

    Scene scene() {
        return scene;
    }

    /** Every node of the window, also of the tabs that aren't open. */
    List<Node> nodes() {
        List<Node> found = new ArrayList<>();
        collect(scene.getRoot(), found);
        return found;
    }

    <T extends Node> T only(Class<T> type) {
        return only(type, _ -> true);
    }

    <T extends Node> T only(Class<T> type, Predicate<T> wanted) {
        List<T> found = nodes().stream().filter(type::isInstance).map(type::cast).filter(wanted).toList();
        if (found.size() != 1) {
            throw new AssertionError(found.size() + " of " + type.getSimpleName());
        }
        return found.getFirst();
    }

    private static void collect(Node node, List<Node> found) {
        found.add(node);
        if (node instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(child -> collect(child, found));
        }
    }
}
