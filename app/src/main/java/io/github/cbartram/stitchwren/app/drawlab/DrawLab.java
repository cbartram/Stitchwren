// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

import atlantafx.base.theme.CupertinoDark;
import atlantafx.base.theme.CupertinoLight;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Alert;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

/**
 * The window of the drawing experiment.
 */
public final class DrawLab {
    private static final int SAMPLE_STITCHES = 100_000;
    /** A wheel sends no end of gesture, so a pause counts as one. */
    private static final long WHEEL_ZOOM_PAUSE_NANOS = 200_000_000;

    /** What to do without a person. */
    public enum Script {
        NONE,
        /** Measure everything, print the result and exit. */
        MEASURE,
        /** Exit as soon as the design is on screen, which proves that a packaged app starts. */
        SMOKE
    }

    private static final long SMOKE_NANOS = 2_000_000_000L;

    private final Stage stage;
    private final Script script;
    private final Canvas canvas = new Canvas();
    private final Label readout = new Label();
    private final Label events = new Label();
    private final EventLog log = new EventLog();
    private final FrameTimes times = new FrameTimes(120);
    private final Map<DrawMode, Painter> painters = new EnumMap<>(DrawMode.class);
    private final Menu viewMenu = new Menu("View");
    private final CheckMenuItem darkItem = new CheckMenuItem("Dark");

    private View view = new View(0, 0, 8);
    private DrawMode mode = DrawMode.TILES;
    private String designName = "Sample";
    private int stitches = SAMPLE_STITCHES;
    private boolean dirty = true;
    private boolean pinching;
    private long wheelZoomUntil;
    private boolean dark;
    private double dragX;
    private double dragY;
    private Measurement measurement;
    private String report = "";

    public DrawLab(Stage stage, Script script) {
        this.stage = stage;
        this.script = script;
        painters.put(DrawMode.CANVAS, new CanvasPainter());
        painters.put(DrawMode.TILES, new TilePainter(() -> dirty = true));
    }

    public void show() {
        Pane drawing = new Pane(canvas, readout, events);
        canvas.widthProperty().bind(drawing.widthProperty());
        canvas.heightProperty().bind(drawing.heightProperty());
        canvas.widthProperty().addListener(_ -> dirty = true);
        canvas.heightProperty().addListener(_ -> dirty = true);
        readout.relocate(12, 10);
        events.layoutXProperty().set(12);
        events.layoutYProperty().bind(drawing.heightProperty().subtract(events.heightProperty()).subtract(10));
        for (Label label : List.of(readout, events)) {
            label.setMouseTransparent(true);
            label.setStyle("-fx-background-color: -color-bg-overlay; -fx-padding: 6; -fx-font-family: monospace;");
        }
        connectGestures(drawing);

        BorderPane root = new BorderPane(drawing);
        root.setTop(menuBar());
        Scene scene = new Scene(root, 1400, 930);
        stage.setTitle("Stitchwren drawing experiment");
        stage.setScene(scene);
        followSystemTheme();
        show(SampleDesign.create(SAMPLE_STITCHES));
        stage.setOnShown(_ -> fit());
        stage.show();
        log.add("Java " + System.getProperty("java.version") + ", JavaFX " + System.getProperty("javafx.version")
                + ", " + System.getProperty("os.name") + " " + System.getProperty("os.version") + " "
                + System.getProperty("os.arch") + ", " + Runtime.getRuntime().availableProcessors() + " processors, "
                + "screen scale " + stage.getOutputScaleX());
        new AnimationTimer() {
            private long first;
            private long last;

            @Override
            public void handle(long now) {
                if (last != 0) {
                    times.add((now - last) / 1e6);
                }
                last = now;
                frame(now);
                if (first == 0) {
                    first = now;
                }
                if (script == Script.SMOKE && now - first > SMOKE_NANOS && painters.get(mode).sharp()) {
                    System.out.println("Drew " + stitches + " stitches. " + log.recent());
                    Platform.exit();
                }
            }
        }.start();
        if (script == Script.MEASURE) {
            startMeasurement();
        }
    }

    private void frame(long now) {
        boolean zooming = pinching || now < wheelZoomUntil;
        if (wheelZoomUntil != 0 && now >= wheelZoomUntil) {
            wheelZoomUntil = 0;
            dirty = true;
        }
        if (measurement != null) {
            Measurement.Step step = measurement.advance(now / 1e9, painters.get(mode).sharp());
            mode = step.mode();
            view = step.view();
            zooming = step.zooming();
            dirty = true;
            if (measurement.finished()) {
                finishMeasurement();
            }
        }
        if (dirty) {
            dirty = false;
            painters.get(mode).paint(new Painter.Surface(canvas.getGraphicsContext2D(), canvas.getWidth(),
                    canvas.getHeight(), stage.getOutputScaleX(), dark), view, zooming);
        }
        FrameTimes.Summary summary = times.summary();
        readout.setText(String.format(Locale.ROOT, "%s%n%s, %,d stitches, %.1f px/mm%n%s%s", mode.title(),
                designName, stitches, view.scale(), summary, measurement == null ? "" : "\nMeasuring..."));
    }

    // ---- gestures

    private void connectGestures(Pane drawing) {
        drawing.addEventHandler(ZoomEvent.ANY, this::onZoom);
        drawing.addEventHandler(ScrollEvent.ANY, this::onScroll);
        drawing.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            dragX = event.getX();
            dragY = event.getY();
        });
        drawing.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            view = view.pan(event.getX() - dragX, event.getY() - dragY);
            dragX = event.getX();
            dragY = event.getY();
            dirty = true;
        });
    }

    private void onZoom(ZoomEvent event) {
        double factor = event.getZoomFactor();
        boolean usable = factor > 0 && Double.isFinite(factor);
        record(String.format(Locale.ROOT, "%s factor %.4f total %.4f at %.0f, %.0f%s%s%s", event.getEventType(),
                factor, event.getTotalZoomFactor(), event.getX(), event.getY(), event.isInertia() ? " inertia" : "",
                event.isDirect() ? " direct" : "", usable ? "" : " IGNORED"));
        EventType<? extends ZoomEvent> type = event.getEventType();
        if (type == ZoomEvent.ZOOM_STARTED) {
            pinching = true;
        } else if (type == ZoomEvent.ZOOM_FINISHED) {
            pinching = false;
        } else if (usable) {
            zoom(factor, event.getX(), event.getY());
        }
        dirty = true;
    }

    private void onScroll(ScrollEvent event) {
        EventType<? extends ScrollEvent> type = event.getEventType();
        if (type != ScrollEvent.SCROLL) {
            record(type + " fingers " + event.getTouchCount());
            return;
        }
        if (event.isShortcutDown()) {
            wheelZoomUntil = System.nanoTime() + WHEEL_ZOOM_PAUSE_NANOS;
            zoom(Math.pow(1.0025, event.getDeltaY()), event.getX(), event.getY());
        } else if (!pinching) {
            view = view.pan(event.getDeltaX(), event.getDeltaY());
            dirty = true;
        }
    }

    private void zoom(double factor, double x, double y) {
        view = view.zoom(factor, x - canvas.getWidth() / 2, y - canvas.getHeight() / 2);
        dirty = true;
    }

    private void record(String line) {
        log.add(line);
        events.setText(log.recent());
    }

    private void fit() {
        view = View.fit(canvas.getWidth(), canvas.getHeight(), Painter.FIELD_MM);
        dirty = true;
    }

    // ---- menus

    private MenuBar menuBar() {
        Menu file = new Menu("File", null,
                item("Open...", "Shortcut+O", this::open),
                item("Show the sample", null, () -> {
                    designName = "Sample";
                    show(SampleDesign.create(SAMPLE_STITCHES));
                }),
                new SeparatorMenuItem(),
                item("Measure all", "Shortcut+M", this::startMeasurement),
                item("Copy results and log", "Shortcut+Shift+C", this::copyResults));
        ToggleGroup group = new ToggleGroup();
        for (DrawMode each : DrawMode.values()) {
            RadioMenuItem item = new RadioMenuItem(each.title());
            item.setToggleGroup(group);
            item.setSelected(each == mode);
            item.setAccelerator(KeyCombination.valueOf("Shortcut+" + (each.ordinal() + 1)));
            item.setOnAction(_ -> {
                mode = each;
                dirty = true;
            });
            viewMenu.getItems().add(item);
        }
        darkItem.setOnAction(_ -> setDark(darkItem.isSelected()));
        viewMenu.getItems().addAll(new SeparatorMenuItem(),
                item("Zoom in", "Shortcut+Equals", () -> zoom(1.25, canvas.getWidth() / 2, canvas.getHeight() / 2)),
                item("Zoom out", "Shortcut+Minus", () -> zoom(0.8, canvas.getWidth() / 2, canvas.getHeight() / 2)),
                item("Show the whole hoop", "Shortcut+0", this::fit),
                new SeparatorMenuItem(), darkItem);
        MenuBar bar = new MenuBar(file, viewMenu);
        bar.setUseSystemMenuBar(true);
        return bar;
    }

    private static MenuItem item(String title, String shortcut, Runnable action) {
        MenuItem item = new MenuItem(title);
        if (shortcut != null) {
            item.setAccelerator(KeyCombination.valueOf(shortcut));
        }
        item.setOnAction(_ -> action.run());
        return item;
    }

    private void open() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open a design");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Embroidery designs", "*.pes", "*.dst",
                "*.PES", "*.DST"));
        File file = chooser.showOpenDialog(stage);
        if (file == null) {
            return;
        }
        try {
            var codec = DesignCodecs.forFileName(file.getName())
                    .orElseThrow(() -> new IOException("Only .pes and .dst files can be opened"));
            StitchPlan plan = codec.read(ByteBuffer.wrap(Files.readAllBytes(file.toPath()))).plan();
            designName = file.getName();
            show(plan);
        } catch (IOException | DesignFormatException e) {
            Alert alert = new Alert(Alert.AlertType.ERROR, e.getMessage());
            alert.initOwner(stage);
            alert.setHeaderText("This file can't be opened");
            alert.show();
        }
    }

    private void show(StitchPlan plan) {
        Segments segments = Segments.of(plan);
        stitches = plan.stitchCount();
        painters.values().forEach(painter -> painter.show(segments));
        dirty = true;
    }

    // ---- light and dark

    private void followSystemTheme() {
        Platform.Preferences preferences = Platform.getPreferences();
        setDark(preferences.getColorScheme() == ColorScheme.DARK);
        preferences.colorSchemeProperty().addListener((_, _, scheme) -> setDark(scheme == ColorScheme.DARK));
    }

    private void setDark(boolean next) {
        dark = next;
        darkItem.setSelected(next);
        Application.setUserAgentStylesheet(
                (next ? new CupertinoDark() : new CupertinoLight()).getUserAgentStylesheet());
        dirty = true;
    }

    // ---- measuring

    private void startMeasurement() {
        measurement = new Measurement(1400, 900);
    }

    private void finishMeasurement() {
        report = String.join("\n", measurement.results());
        measurement = null;
        report.lines().forEach(this::record);
        fit();
        if (script == Script.MEASURE) {
            System.out.println(report);
            Platform.exit();
        }
    }

    private void copyResults() {
        ClipboardContent content = new ClipboardContent();
        try {
            content.putString(Files.readString(log.file()));
        } catch (IOException e) {
            content.putString(report + "\n" + log.recent());
        }
        Clipboard.getSystemClipboard().setContent(content);
    }
}
