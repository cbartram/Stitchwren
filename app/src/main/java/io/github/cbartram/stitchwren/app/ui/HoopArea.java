// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.hoop.HoopModel;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.hoop.TileScheduler;
import io.github.cbartram.stitchwren.app.hoop.WheelGesture;
import io.github.cbartram.stitchwren.app.hoop.WheelSettings;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.IntBuffer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Rectangle2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Screen;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * The middle of the window: the hoop with the design in it. A drag moves it, and a pinch or the wheel with Ctrl or
 * Command zooms. Whether the wheel and two fingers move or zoom it by themselves is chosen in the View menu. With the
 * keyboard focus, the arrow keys move it.
 *
 * <p>Each tile is an image of its own on top of the fabric color. A {@code Canvas} would draw at the next whole screen
 * scale and shrink the result, which blurs the picture at scales such as 150%.
 */
final class HoopArea extends Region implements MenuSource {
    /** The fabric stays light in the dark theme too, so that black thread can be seen on it. */
    private static final int LIGHT_FABRIC = 0xF6F3EC;
    private static final int DARK_FABRIC = 0xCFCCC4;
    /** A wheel sends no end of gesture, so a pause counts as one. */
    private static final Duration ZOOM_PAUSE = Duration.millis(200);
    /** How much one step of the menu or the keyboard zooms. */
    private static final double STEP = 1.25;
    private static final double WHEEL_ZOOM = 1.0025;
    private static final double ARROW_PIXELS = 50;

    private final DesignViewModel designs;
    private final MachineViewModel machines;
    private final ReadOnlyBooleanProperty dark;
    private final Rectangle fabric = new Rectangle();
    /** Holds one {@link ImageView} for each tile on screen. */
    private final Group tileViews = new Group();
    private final Rectangle clip = new Rectangle();
    private final Region focusRing = new Region();
    private final Label message = new Label();
    private final WheelGesture wheel = new WheelGesture();
    private WheelSettings wheelSettings;
    private final ReadOnlyObjectWrapper<StitchPlan> drawnPlan = new ReadOnlyObjectWrapper<>(this, "drawnPlan");
    private final PauseTransition settle = new PauseTransition(ZOOM_PAUSE);
    private final AnimationTimer painter = new AnimationTimer() {
        @Override
        public void handle(long now) {
            if (dirty) {
                paint();
            } else {
                stop();
            }
        }
    };
    /** Held here, so that they aren't collected while the area is in use. */
    private final ObservableValue<Boolean> windowShowing;
    private final ObservableValue<Number> outputScale;
    private TileScheduler<Image> tiles;
    private HoopModel<Image> model;
    private boolean dirty;
    private boolean zooming;
    private boolean pinching;
    /** Whether a part of the open design couldn't be drawn. */
    private boolean cantDraw;
    private double dragX;
    private double dragY;

    HoopArea(DesignViewModel designs, MachineViewModel machines, SettingsStore store, ReadOnlyBooleanProperty dark) {
        this.wheelSettings = WheelSettings.load(store);
        this.designs = designs;
        this.machines = machines;
        this.dark = dark;
        getStyleClass().add("hoop");
        getStylesheets().add(HoopArea.class.getResource("hoop.css").toExternalForm());
        message.getStyleClass().add("hoop-message");
        message.setWrapText(true);
        message.setMouseTransparent(true);
        focusRing.getStyleClass().add("hoop-focus");
        focusRing.setMouseTransparent(true);
        focusRing.visibleProperty().bind(focusedProperty());
        // Their sizes follow the area, so they must not say how large the area would like to be.
        fabric.setManaged(false);
        tileViews.setManaged(false);
        tileViews.setClip(clip);
        fabric.setMouseTransparent(true);
        tileViews.setMouseTransparent(true);
        getChildren().addAll(fabric, tileViews, focusRing, message);
        setMinSize(0, 0);
        setFocusTraversable(true);
        setAccessibleText("Hoop");
        start();

        designs.planProperty().addListener(_ -> {
            cantDraw = false;
            showDesign();
        });
        designs.selectedBlockProperty().addListener(_ -> showDesign());
        designs.loadingProperty().addListener(_ -> updateMessage());
        machines.machineProperty().addListener(_ -> showDesign());
        dark.addListener(_ -> showDesign());
        settle.setOnFinished(_ -> stopZooming());
        connectInput();

        windowShowing = sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty);
        windowShowing.addListener((_, _, showing) -> {
            if (Boolean.TRUE.equals(showing)) {
                start();
            } else {
                release();
            }
        });
        outputScale = sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::outputScaleXProperty);
        outputScale.addListener(_ -> invalidate());
        sceneProperty().addListener((_, before, scene) -> {
            if (before != null) {
                before.removeEventHandler(KeyEvent.KEY_PRESSED, this::onShortcut);
            }
            if (scene != null) {
                scene.addEventHandler(KeyEvent.KEY_PRESSED, this::onShortcut);
            }
        });
        updateMessage();
    }

    /** The plan in the picture on screen, or null when it shows no design. */
    ReadOnlyObjectProperty<StitchPlan> drawnPlanProperty() {
        return drawnPlan.getReadOnlyProperty();
    }

    @Override
    public List<MenuItem> viewItems() {
        return List.of(
                item("Zoom in", "Shortcut+Equals", () -> zoomStep(STEP)),
                item("Zoom out", "Shortcut+Minus", () -> zoomStep(1 / STEP)),
                item("Whole hoop", "Shortcut+0", this::showWholeHoop),
                item("Real size", "Shortcut+1", this::showRealSize),
                wheelMenu());
    }

    private Menu wheelMenu() {
        Menu menu = new Menu("Mouse wheel over the hoop");
        ToggleGroup use = new ToggleGroup();
        for (WheelSettings.Use value : WheelSettings.Use.values()) {
            menu.getItems().add(choice(value.title(), use, value == wheelSettings.use(),
                    () -> wheelSettings = new WheelSettings(value, wheelSettings.speed())));
        }
        menu.getItems().add(new SeparatorMenuItem());
        ToggleGroup speed = new ToggleGroup();
        for (WheelSettings.Speed value : WheelSettings.Speed.values()) {
            menu.getItems().add(choice(value.title(), speed, value == wheelSettings.speed(),
                    () -> wheelSettings = new WheelSettings(wheelSettings.use(), value)));
        }
        return menu;
    }

    private static RadioMenuItem choice(String title, ToggleGroup group, boolean selected, Runnable action) {
        RadioMenuItem item = new RadioMenuItem(title);
        item.setToggleGroup(group);
        item.setSelected(selected);
        item.setOnAction(_ -> action.run());
        return item;
    }

    /** Remembers what the wheel does for the next start. */
    void saveSettings(SettingsStore store) throws IOException {
        wheelSettings.save(store);
    }

    /** Where the view is, or null after the window closed. */
    HoopView view() {
        return model == null ? null : model.view();
    }

    private static MenuItem item(String title, String shortcut, Runnable action) {
        MenuItem item = new MenuItem(title);
        item.setAccelerator(KeyCombination.valueOf(shortcut));
        item.setOnAction(_ -> action.run());
        return item;
    }

    @Override
    protected void layoutChildren() {
        focusRing.resizeRelocate(0, 0, getWidth(), getHeight());
        double width = Math.min(getWidth() - 24, message.prefWidth(-1));
        double height = message.prefHeight(width);
        boolean centered = designs.planProperty().get() == null;
        message.resizeRelocate((getWidth() - width) / 2, centered ? getHeight() * 0.7 - height / 2 : 12, width,
                height);
        if (fabric.getWidth() != getWidth() || fabric.getHeight() != getHeight()) {
            fabric.setWidth(getWidth());
            fabric.setHeight(getHeight());
            clip.setWidth(getWidth());
            clip.setHeight(getHeight());
            if (model != null) {
                model.resize(getWidth(), getHeight());
                paint();
            }
        }
    }

    /** Runs while the window shows. A test of a window that is never shown starts it. */
    void start() {
        if (tiles != null) {
            return;
        }
        tiles = new TileScheduler<>(HoopArea::toImage, Platform::runLater, this::invalidate,
                Math.max(1, Runtime.getRuntime().availableProcessors() - 2), TileScheduler.MAX_TILES);
        model = new HoopModel<>(tiles);
        model.resize(fabric.getWidth(), fabric.getHeight());
        showDesign();
    }

    /** Stops the threads and lets go of the tiles and the design. */
    private void release() {
        if (tiles == null) {
            return;
        }
        painter.stop();
        settle.stop();
        tiles.close();
        tiles = null;
        model = null;
        tileViews.getChildren().clear();
    }

    private void showDesign() {
        if (model == null) {
            return;
        }
        model.show(designs.design().orElse(null), designs.planProperty().get(),
                designs.selectedBlockProperty().get(), machines.field(), dark.get() ? DARK_FABRIC : LIGHT_FABRIC);
        // A newly opened design has no picture yet.
        drawnPlan.set(model.drawnPlan());
        updateMessage();
        invalidate();
    }

    private void updateMessage() {
        StitchPlan plan = designs.planProperty().get();
        String text = null;
        if (designs.loadingProperty().get()) {
            text = "Opening…";
        } else if (cantDraw) {
            text = "This design can't be shown. It may lie too far from the hoop center.";
        } else if (plan == null) {
            text = "Drop a .pes, .dst or .stitchwren file here";
        } else if (plan.stitchCount() == 0) {
            text = "This design has no stitches.";
        }
        message.setText(text);
        message.setVisible(text != null);
        requestLayout();
    }

    /** Paints with the next frame. */
    private void invalidate() {
        dirty = true;
        painter.start();
    }

    /** Paints at once, and returns whether the picture is complete and sharp. */
    private boolean paint() {
        dirty = false;
        if (model == null) {
            return false;
        }
        double ratio = pixelRatio();
        TileScheduler.Picture<Image> picture = model.picture(ratio, zooming);
        if (picture == null) {
            return false;
        }
        fabric.setFill(Color.rgb(picture.fabric() >> 16 & 0xFF, picture.fabric() >> 8 & 0xFF,
                picture.fabric() & 0xFF));
        showTiles(picture.tiles(), ratio);
        if (cantDraw != picture.failed()) {
            cantDraw = picture.failed();
            updateMessage();
        }
        drawnPlan.set(model.drawnPlan());
        return picture.sharp();
    }

    /** Puts the tiles on screen. The views are used again, so that a moving picture makes no new nodes. */
    private void showTiles(List<TileScheduler.Placed<Image>> placed, double ratio) {
        List<Node> views = tileViews.getChildren();
        if (views.size() > placed.size()) {
            views.subList(placed.size(), views.size()).clear();
        }
        while (views.size() < placed.size()) {
            views.add(new ImageView());
        }
        for (int i = 0; i < placed.size(); i++) {
            TileScheduler.Placed<Image> tile = placed.get(i);
            ImageView view = (ImageView) views.get(i);
            view.setImage(tile.image());
            view.setX(tile.left() / ratio);
            view.setY(tile.top() / ratio);
            view.setFitWidth((tile.right() - tile.left()) / ratio);
            view.setFitHeight((tile.bottom() - tile.top()) / ratio);
        }
    }

    private double pixelRatio() {
        return getScene() == null || getScene().getWindow() == null ? 1 : getScene().getWindow().getOutputScaleX();
    }

    private static Image toImage(BufferedImage picture) {
        int[] pixels = ((DataBufferInt) picture.getRaster().getDataBuffer()).getData();
        // The pictures of the renderer are opaque, so their pixels are also valid with premultiplied alpha.
        return new WritableImage(new PixelBuffer<>(picture.getWidth(), picture.getHeight(), IntBuffer.wrap(pixels),
                PixelFormat.getIntArgbPreInstance()));
    }

    private void connectInput() {
        addEventHandler(ZoomEvent.ZOOM_STARTED, _ -> pinching = true);
        addEventHandler(ZoomEvent.ZOOM_FINISHED, _ -> {
            pinching = false;
            stopZooming();
        });
        addEventHandler(ZoomEvent.ZOOM, event -> {
            zoomGesture(event.getZoomFactor(), event.getX(), event.getY());
            event.consume();
        });
        addEventHandler(ScrollEvent.SCROLL, event -> {
            double speed = wheelSettings.speed().factor();
            switch (wheel.action(wheelSettings.use(), event.isShortcutDown(), event.isInertia(), pinching)) {
                case ZOOM -> {
                    // Sideways, also with Shift on a mouse wheel, there is nothing to zoom, so the design moves.
                    if (Math.abs(event.getDeltaX()) > Math.abs(event.getDeltaY())) {
                        pan(speed * event.getDeltaX(), 0);
                    } else {
                        zoomGesture(Math.pow(WHEEL_ZOOM, speed * event.getDeltaY()), event.getX(), event.getY());
                    }
                }
                case MOVE -> pan(speed * event.getDeltaX(), speed * event.getDeltaY());
                case NOTHING -> { }
            }
            event.consume();
        });
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            requestFocus();
            pinching = false;
            dragX = event.getX();
            dragY = event.getY();
        });
        addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            // A touch screen already scrolls.
            if (event.getButton() == MouseButton.PRIMARY && !event.isSynthesized()) {
                pan(event.getX() - dragX, event.getY() - dragY);
            }
            dragX = event.getX();
            dragY = event.getY();
        });
        addEventHandler(KeyEvent.KEY_PRESSED, this::onArrow);
    }

    private void onArrow(KeyEvent event) {
        if (event.isShortcutDown() || event.isAltDown()) {
            return;
        }
        // The arrow says where to look, so the picture moves the other way.
        switch (event.getCode()) {
            case LEFT -> pan(ARROW_PIXELS, 0);
            case RIGHT -> pan(-ARROW_PIXELS, 0);
            case UP -> pan(0, ARROW_PIXELS);
            case DOWN -> pan(0, -ARROW_PIXELS);
            default -> {
                return;
            }
        }
        event.consume();
    }

    /** The other keys that people use for the commands of the View menu. */
    private void onShortcut(KeyEvent event) {
        if (!event.isShortcutDown() || event.isAltDown()) {
            return;
        }
        KeyCode key = event.getCode();
        if (key == KeyCode.PLUS || key == KeyCode.ADD || key == KeyCode.EQUALS && event.isShiftDown()) {
            zoomStep(STEP);
        } else if (key == KeyCode.SUBTRACT) {
            zoomStep(1 / STEP);
        } else if (key == KeyCode.NUMPAD0) {
            showWholeHoop();
        } else if (key == KeyCode.NUMPAD1) {
            showRealSize();
        } else {
            return;
        }
        event.consume();
    }

    private void zoomGesture(double factor, double x, double y) {
        if (model == null || !(factor > 0) || !Double.isFinite(factor)) {
            return;
        }
        zooming = true;
        settle.playFromStart();
        model.zoom(factor, x - getWidth() / 2, y - getHeight() / 2);
        invalidate();
    }

    private void stopZooming() {
        settle.stop();
        if (zooming) {
            zooming = false;
            invalidate();
        }
    }

    private void pan(double dx, double dy) {
        if (model != null) {
            model.pan(dx, dy);
            invalidate();
        }
    }

    private void zoomStep(double factor) {
        if (model != null) {
            model.zoom(factor, 0, 0);
            invalidate();
        }
    }

    private void showWholeHoop() {
        if (model != null) {
            model.showWholeHoop();
            invalidate();
        }
    }

    private void showRealSize() {
        if (model != null) {
            model.showRealSize(screen().getDpi());
            invalidate();
        }
    }

    /** The screen that shows most of the window. */
    private Screen screen() {
        Window window = getScene() == null ? null : getScene().getWindow();
        if (window == null) {
            return Screen.getPrimary();
        }
        Rectangle2D bounds = new Rectangle2D(window.getX(), window.getY(), window.getWidth(), window.getHeight());
        return Screen.getScreensForRectangle(bounds).stream()
                .max(Comparator.comparingDouble(screen -> overlap(screen.getBounds(), bounds)))
                .orElse(Screen.getPrimary());
    }

    private static double overlap(Rectangle2D a, Rectangle2D b) {
        return Math.max(0, Math.min(a.getMaxX(), b.getMaxX()) - Math.max(a.getMinX(), b.getMinX()))
                * Math.max(0, Math.min(a.getMaxY(), b.getMaxY()) - Math.max(a.getMinY(), b.getMinY()));
    }

    /** The view that shows the whole hoop, for the measurement of the frame rate. */
    HoopView wholeView() {
        return model.wholeView();
    }

    /** Sets the view, paints at once and returns whether the picture is complete and sharp. */
    boolean paint(HoopView view, boolean stillZooming) {
        zooming = stillZooming;
        model.view(view);
        return paint();
    }

    /** What the frame rate depends on. */
    String description() {
        return String.format(Locale.ROOT,
                "canvas %.0f x %.0f, screen scale %.2f, %.0f dpi, whole hoop at %.1f px/mm", getWidth(), getHeight(),
                pixelRatio(), screen().getDpi(), wholeView().scale() * pixelRatio());
    }
}
