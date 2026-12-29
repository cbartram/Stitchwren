// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.Announcement;
import io.github.cbartram.stitchwren.app.arrange.Arranger;
import io.github.cbartram.stitchwren.app.arrange.Outlines;
import io.github.cbartram.stitchwren.app.hoop.DragLayers;
import io.github.cbartram.stitchwren.app.hoop.HoopModel;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.hoop.TileScheduler;
import io.github.cbartram.stitchwren.app.hoop.WheelGesture;
import io.github.cbartram.stitchwren.app.hoop.WheelSettings;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.watch.SewnScheduler;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.IntBuffer;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.EventHandler;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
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
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * The middle of the window: the hoop with the designs in it. A click picks a design, and a drag on a picked one moves,
 * turns or resizes it, see {@link Arranger}. Every other drag moves the view, as do the middle button and a drag with
 * the space bar held. A pinch or the wheel with Ctrl or Command zooms. Whether the wheel and two fingers move or zoom
 * the view by themselves is chosen in the View menu. With the keyboard focus, the arrow keys move the picked designs,
 * or the view while nothing is picked.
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
    /** Narrower than this, what lies on the hoop keeps closer to its edge. */
    private static final double SMALL_HOOP = 400;
    private static final String VIEW = "view";
    private static final String FLAT = "flat";

    private final DesignViewModel designs;
    private final MachineViewModel machines;
    private final ReadOnlyBooleanProperty dark;
    private final Rectangle fabric = new Rectangle();
    /** Holds one {@link ImageView} for each tile on screen. */
    private final Group tileViews = new Group();
    private final Rectangle clip = new Rectangle();
    private final Rectangle sewnClip = new Rectangle();
    private final Outlines outlines;
    private final Arranger arranger;
    private final DragOverlay overlay = new DragOverlay(this::invalidate);
    private final FrameLayer frames = new FrameLayer();
    /** Says in words what a drag does wrong. */
    private final Label warning = new Label();
    private final Set<KeyCode> heldArrows = EnumSet.noneOf(KeyCode.class);
    private final ReadOnlyBooleanWrapper settled = new ReadOnlyBooleanWrapper(this, "settled", true);
    private final WatchViewModel watch;
    private final SewnLayer sewn = new SewnLayer(() -> paint(), this::watchFailed);
    /** Whether the picture part way couldn't be drawn, which the hoop says. */
    private boolean cantWatch;
    private final WatchBanner banner;
    private final BooleanProperty flat = new SimpleBooleanProperty(this, "flat");
    /** Moves a playing design on by the time that passed. */
    private final AnimationTimer clock = new AnimationTimer() {
        private long last;

        @Override
        public void start() {
            last = 0;
            super.start();
        }

        @Override
        public void handle(long now) {
            if (last != 0) {
                watch.tick((now - last) / 1e9);
            }
            last = now;
        }
    };
    private final ObservableValue<Boolean> windowIconified;
    private boolean spaceHeld;
    /** The button that began what the mouse does, or null. */
    private MouseButton held;
    /** Where the pointer was last, from the middle of the canvas. */
    private double pointerX;
    private double pointerY;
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
    private final ObservableValue<Boolean> windowFocused;
    private TileScheduler<Image> tiles;
    private HoopModel<Image> model;
    private boolean dirty;
    private boolean zooming;
    private boolean pinching;
    /** Whether a part of the open design couldn't be drawn. */
    private boolean cantDraw;
    private final EventHandler<KeyEvent> sceneKeys = this::onKeyWhileChanging;
    private final EventHandler<KeyEvent> sceneReleases = this::onReleaseWhileChanging;
    private final EventHandler<MouseEvent> scenePresses = _ -> commitKeys();
    private final ChangeListener<Boolean> windowFocus = (_, _, focused) -> {
        if (!focused) {
            letGo();
        }
    };

    HoopArea(DesignViewModel designs, MachineViewModel machines, SettingsStore store, ReadOnlyBooleanProperty dark,
             Outlines outlines) {
        this.wheelSettings = WheelSettings.load(store);
        this.designs = designs;
        this.machines = machines;
        this.dark = dark;
        // Before the listeners below, so that they find the whole design shown after a change.
        this.watch = new WatchViewModel(designs.planProperty(), designs.documentProperty());
        this.banner = new WatchBanner(watch, this::requestFocus);
        flat.set(Boolean.parseBoolean(store.load(VIEW).getProperty(FLAT)));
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
        this.outlines = outlines;
        arranger = new Arranger(designs, outlines, machines);
        overlay.setClip(new Rectangle());
        warning.getStyleClass().add("hoop-warning");
        warning.setMouseTransparent(true);
        warning.setManaged(false);
        warning.setVisible(false);
        frames.setClip(new Rectangle());
        sewn.setManaged(false);
        sewnClip.setManaged(false);
        sewn.setClip(sewnClip);
        getChildren().addAll(fabric, tileViews, sewn, overlay, frames, focusRing, message, warning, banner);
        setMinSize(0, 0);
        setFocusTraversable(true);
        start();
        arranger.onChange(this::invalidate);
        outlines.arrangementProperty().addListener(_ -> {
            announce();
            invalidate();
        });
        designs.pickedDesignsProperty().addListener(_ -> {
            announce();
            invalidate();
            if (designs.pickedDesignsProperty().get().isEmpty()) {
                overlay.forget();
            }
            // Drawn ahead, so that the picture is there when the drag begins.
            Platform.runLater(this::prepareDrag);
        });
        designs.workingProperty().addListener((_, _, _) -> invalidate());
        machines.unitProperty().addListener(_ -> announce());
        machines.machineProperty().addListener(_ -> announce());
        focusedProperty().addListener((_, _, focused) -> {
            if (!focused) {
                letGo();
            }
        });
        announce();

        designs.planProperty().addListener(_ -> {
            cantDraw = false;
            cantWatch = false;
            showDesign();
        });
        designs.selectedBlockProperty().addListener(_ -> showDesign());
        designs.loadingProperty().addListener(_ -> updateMessage());
        machines.machineProperty().addListener(_ -> showDesign());
        dark.addListener(_ -> showDesign());
        flat.addListener(_ -> showDesign());
        watch.shownProperty().addListener(_ -> invalidate());
        watch.positionProperty().addListener(_ -> {
            if (cantWatch && watch.watching()) {
                cantWatch = false;
                updateMessage();
            }
            invalidate();
        });
        watch.directionProperty().addListener((_, _, direction) -> {
            if (direction == WatchViewModel.Direction.STOPPED) {
                clock.stop();
            } else {
                clock.start();
            }
        });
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
                before.removeEventFilter(KeyEvent.KEY_PRESSED, sceneKeys);
                before.removeEventFilter(KeyEvent.KEY_RELEASED, sceneReleases);
                before.removeEventFilter(MouseEvent.MOUSE_PRESSED, scenePresses);
            }
            if (scene != null) {
                scene.addEventHandler(KeyEvent.KEY_PRESSED, this::onShortcut);
                scene.addEventFilter(KeyEvent.KEY_PRESSED, sceneKeys);
                scene.addEventFilter(KeyEvent.KEY_RELEASED, sceneReleases);
                scene.addEventFilter(MouseEvent.MOUSE_PRESSED, scenePresses);
            }
        });
        // Nothing plays in a window that nobody can see.
        windowIconified = sceneProperty().flatMap(Scene::windowProperty)
                .flatMap(window -> window instanceof Stage stage ? stage.iconifiedProperty() : null);
        windowIconified.addListener((_, _, iconified) -> {
            if (Boolean.TRUE.equals(iconified)) {
                watch.stop();
            }
        });
        windowFocused = sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::focusedProperty);
        windowFocused.addListener(windowFocus);
        updateMessage();
    }

    /** How far the design that the hoop shows is sewn. */
    WatchViewModel watch() {
        return watch;
    }

    /** The plan in the picture on screen, or null when it shows no design. */
    ReadOnlyObjectProperty<StitchPlan> drawnPlanProperty() {
        return drawnPlan.getReadOnlyProperty();
    }

    /** Where the designs are, for the other parts of the window that arrange them. */
    Outlines outlines() {
        return outlines;
    }

    DesignViewModel designs() {
        return designs;
    }

    /** False from the start of a drag until the tiles show what it changed. */
    ReadOnlyBooleanProperty settledProperty() {
        return settled.getReadOnlyProperty();
    }

    /** Whether the dragged designs are shown as pictures that move. */
    boolean showsDragPictures() {
        return overlay.showsPictures();
    }

    /** The frames of the picked designs, as they are on screen. */
    List<Arranger.Framed> pickedFrames() {
        return model == null ? List.of() : arranger.frames(model.view());
    }

    @Override
    public List<MenuItem> viewItems() {
        return List.of(
                item("Zoom in", "Shortcut+Equals", () -> zoomStep(STEP)),
                item("Zoom out", "Shortcut+Minus", () -> zoomStep(1 / STEP)),
                item("Whole hoop", "Shortcut+0", this::showWholeHoop),
                item("Real size", "Shortcut+1", this::showRealSize),
                wheelMenu(),
                flatItem());
    }

    private CheckMenuItem flatItem() {
        CheckMenuItem item = new CheckMenuItem("Flat threads");
        item.selectedProperty().bindBidirectional(flat);
        return item;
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
        Properties view = store.load(VIEW);
        view.setProperty(FLAT, Boolean.toString(flat.get()));
        store.save(VIEW, view);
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
        warning.autosize();
        warning.relocate(Math.rint((getWidth() - warning.getWidth()) / 2), 12);
        showBanner();
        sewnClip.setWidth(getWidth());
        sewnClip.setHeight(getHeight());
        if (fabric.getWidth() != getWidth() || fabric.getHeight() != getHeight()) {
            for (Node clipped : new Node[] {overlay, frames}) {
                ((Rectangle) clipped.getClip()).setWidth(getWidth());
                ((Rectangle) clipped.getClip()).setHeight(getHeight());
            }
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

    /** Stops the threads and lets go of the tiles and the design. Runs when the window hides, and a test calls it. */
    void release() {
        if (tiles == null) {
            return;
        }
        painter.stop();
        settle.stop();
        watch.stop();
        clock.stop();
        sewn.close();
        tiles.close();
        tiles = null;
        model = null;
        tileViews.getChildren().clear();
        arranger.cancel();
        overlay.close();
    }

    private void showDesign() {
        if (model == null) {
            return;
        }
        model.show(designs.design().orElse(null), designs.planProperty().get(),
                designs.selectedBlockProperty().get(), machines.field(), dark.get() ? DARK_FABRIC : LIGHT_FABRIC,
                flat.get());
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
        } else if (cantWatch) {
            text = "Showing part way isn't possible, so all is shown.";
        } else if (cantDraw) {
            text = "This layout can't be shown. It may lie too far from the hoop center.";
        } else if (plan == null) {
            text = "Drop a .pes, .dst or .stitchwren file here";
        } else if (plan.stitchCount() == 0) {
            text = "This layout has no stitches.";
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
        showSewn(picture.fabric(), ratio);
        showArranging(picture.complete() || picture.failed());
        return picture.sharp();
    }

    private void watchFailed() {
        cantWatch = true;
        watch.showAll();
        updateMessage();
    }

    /** As wide as its words, and never wider than the hoop. It lies on the hoop and moves nothing. */
    private void showBanner() {
        double margin = getWidth() < SMALL_HOOP ? 6 : 12;
        double wide = banner.update(Math.max(0, getWidth() - 2 * margin));
        banner.resizeRelocate(margin, margin, wide, banner.prefHeight(wide));
    }

    /** Whether there is a next thread that the banner has no room for. */
    ReadOnlyBooleanProperty nextThreadElsewhereProperty() {
        return banner.threadElsewhereProperty();
    }

    /** While only a part is sewn, its picture covers the one of the whole design. */
    private void showSewn(int shownFabric, double ratio) {
        StitchPlan plan = designs.planProperty().get();
        if (watch.watching()) {
            int plain = dark.get() ? DARK_FABRIC : LIGHT_FABRIC;
            HoopView view = model.view();
            sewn.show(new SewnScheduler.Look(plan, view.scale() * ratio, machines.field(), plain, flat.get()),
                    watch.order(), watch.position(), view, ratio, getWidth(), getHeight(), zooming);
            if (sewn.showsPicture()) {
                watch.showed(sewn.stitches());
            }
            fabric.setFill(Color.rgb(plain >> 16 & 0xFF, plain >> 8 & 0xFF, plain & 0xFF));
        } else {
            sewn.close();
        }
        tileViews.setVisible(!sewn.showsPicture());
        showBanner();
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

    /**
     * Brings the frames, the warning and the pictures of a drag up to date.
     *
     * @param complete whether the tiles of the shown plan are all there
     */
    private void showArranging(boolean complete) {
        HoopView view = model.view();
        Arranger.Live live = arranger.live().orElse(null);
        if (live != null) {
            // Designs are moved as a whole.
            watch.showAll();
        }
        frames.show(pickedFrames(), arranger.hasHandles(), live == null ? List.of() : live.guides(), view,
                getWidth(), getHeight());
        String outside = live == null ? ""
                : Announcement.outside(live.outside().stream().map(designs::nameOf).toList());
        if (!outside.equals(warning.getText())) {
            warning.setText(outside);
            warning.setVisible(!outside.isEmpty());
            requestLayout();
        }
        if (live != null) {
            DragLayers.Request request = dragRequest(live.document(), live.ids());
            overlay.prepare(request);
            if (overlay.show(request, pixelRatio())) {
                overlay.move(live.motion());
            }
        } else if (overlay.showsPictures() && designs.planIsCurrent()
                && (cantDraw || complete && model.drawnPlan() == designs.planProperty().get())) {
            // The tiles show the same now, so the pictures go in the same frame.
            overlay.hide();
        }
        overlay.follow(view);
        settled.set(live == null && !overlay.showsPictures());
    }

    private DragLayers.Request dragRequest(Document document, Set<ObjectId> moving) {
        HoopView view = model.view();
        double ratio = pixelRatio();
        Map<ObjectId, Transform> refit = outlines.arrangement().refit();
        return new DragLayers.Request(refit.isEmpty() ? document : document.withTransforms(refit), moving,
                view.centerX(), view.centerY(), view.scale() * ratio, (int) Math.ceil(getWidth() * ratio),
                (int) Math.ceil(getHeight() * ratio), dark.get() ? DARK_FABRIC : LIGHT_FABRIC, machines.field(),
                designs.selectedBlockProperty().get(), flat.get());
    }

    /** Draws the pictures of a drag of the picked designs ahead. */
    private void prepareDrag() {
        Set<ObjectId> picked = designs.pickedDesignsProperty().get();
        if (model != null && !picked.isEmpty() && designs.planIsCurrent() && getWidth() > 0 && getHeight() > 0
                && arranger.live().isEmpty()) {
            overlay.prepare(dragRequest(designs.documentProperty().get(), Set.copyOf(picked)));
        }
    }

    private void announce() {
        List<Outlines.Item> picked = outlines.arrangement().among(designs.pickedDesignsProperty().get());
        String text = Announcement.of(picked.stream().map(item -> designs.nameOf(item.id())).toList(),
                picked.stream().map(Outlines.Item::placed).toList(),
                picked.isEmpty() ? null : outlines.arrangement().written(picked), arranger.field(),
                machines.unit());
        if (!text.equals(getAccessibleText())) {
            setAccessibleText(text);
            notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        }
    }

    static Image toImage(BufferedImage picture) {
        int[] pixels = ((DataBufferInt) picture.getRaster().getDataBuffer()).getData();
        // The pictures of the renderer are opaque, and those of a drag have their colors multiplied already.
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
            boolean middle = event.getButton() == MouseButton.MIDDLE;
            // Another button during a drag changes nothing.
            if ((middle || event.getButton() == MouseButton.PRIMARY)
                    && !(event.isPrimaryButtonDown() && event.isMiddleButtonDown())) {
                held = event.getButton();
                press(event.getX(), event.getY(), middle ? Arranger.Button.MIDDLE : Arranger.Button.PRIMARY);
            }
        });
        addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            // A touch screen already scrolls.
            if (!event.isSynthesized() && (event.isPrimaryButtonDown() || event.isMiddleButtonDown())) {
                drag(event.getX(), event.getY(), modifiers(event));
            }
        });
        addEventHandler(MouseEvent.MOUSE_RELEASED, event -> {
            if (event.getButton() == held) {
                held = null;
                release(event.getX(), event.getY(), modifiers(event));
            }
        });
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> {
            // The pointer moves with no button down, so a release was lost. A drag changes nothing then.
            if (!arranger.live().map(Arranger.Live::keys).orElse(false)) {
                arranger.cancel();
            }
            point(event.getX(), event.getY());
        });
        addEventHandler(KeyEvent.KEY_PRESSED, this::onKey);
        addEventHandler(KeyEvent.KEY_RELEASED, this::onKeyReleased);
    }

    /** The button of the mouse goes down at a place of this area. */
    void press(double x, double y, Arranger.Button button) {
        if (model == null) {
            return;
        }
        pointerX = x - getWidth() / 2;
        pointerY = y - getHeight() / 2;
        arranger.press(pointerX, pointerY, model.view(), button, spaceHeld);
        if (arranger.holdsDesigns()) {
            prepareDrag();
        }
        showCursor();
    }

    /** The mouse moves with a button down. */
    void drag(double x, double y, Arranger.Modifiers modifiers) {
        if (model == null) {
            return;
        }
        pointerX = x - getWidth() / 2;
        pointerY = y - getHeight() / 2;
        arranger.drag(pointerX, pointerY, model.view(), modifiers).ifPresent(by -> pan(by.dx(), by.dy()));
        showCursor();
        invalidate();
    }

    /** The button of the mouse comes up. */
    void release(double x, double y, Arranger.Modifiers modifiers) {
        if (model == null) {
            return;
        }
        arranger.release(x - getWidth() / 2, y - getHeight() / 2, model.view(), modifiers);
        point(x, y);
        invalidate();
    }

    private void point(double x, double y) {
        pointerX = x - getWidth() / 2;
        pointerY = y - getHeight() / 2;
        showCursor();
    }

    private void showCursor() {
        if (model == null) {
            return;
        }
        setCursor(switch (arranger.cursor(pointerX, pointerY, model.view(), spaceHeld)) {
            case DEFAULT -> Cursor.DEFAULT;
            case MOVE -> Cursor.MOVE;
            case TURN -> Cursor.CROSSHAIR;
            case PAN_READY -> Cursor.OPEN_HAND;
            case PANNING -> Cursor.CLOSED_HAND;
            case RESIZE_ACROSS -> Cursor.H_RESIZE;
            case RESIZE_DOWN -> Cursor.V_RESIZE;
            case RESIZE_FALLING -> Cursor.NW_RESIZE;
            case RESIZE_RISING -> Cursor.NE_RESIZE;
        });
    }

    private static Arranger.Modifiers modifiers(MouseEvent event) {
        return new Arranger.Modifiers(event.isShiftDown(), event.isShortcutDown(), event.isAltDown());
    }

    private static Arranger.Modifiers modifiers(KeyEvent event) {
        return new Arranger.Modifiers(event.isShiftDown(), event.isShortcutDown(), event.isAltDown());
    }

    private void onKey(KeyEvent event) {
        KeyCode key = event.getCode();
        if (key == KeyCode.SPACE) {
            spaceHeld = true;
            showCursor();
        } else if (arranger.key(key, modifiers(event))) {
            if (key.isArrowKey()) {
                heldArrows.add(key);
            }
        } else if (!pans(event)) {
            return;
        }
        event.consume();
    }

    private void onKeyReleased(KeyEvent event) {
        if (event.getCode() == KeyCode.SPACE) {
            spaceHeld = false;
            showCursor();
        } else if (heldArrows.remove(event.getCode()) && heldArrows.isEmpty()) {
            commitKeys();
        }
    }

    /** Moves the view with an arrow key, and says whether it did. */
    private boolean pans(KeyEvent event) {
        if (event.isShortcutDown() || event.isAltDown() || !designs.pickedDesignsProperty().get().isEmpty()) {
            return false;
        }
        // The arrow says where to look, so the picture moves the other way.
        switch (event.getCode()) {
            case LEFT -> pan(ARROW_PIXELS, 0);
            case RIGHT -> pan(-ARROW_PIXELS, 0);
            case UP -> pan(0, ARROW_PIXELS);
            case DOWN -> pan(0, -ARROW_PIXELS);
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * From the press on a design until the button is up, no key reaches a command, so that the drag stays with what was
     * pressed, and nothing can save or send the stitches from before it. A key that isn't an arrow ends a move with the arrow keys first.
     */
    private void onKeyWhileChanging(KeyEvent event) {
        Arranger.Live live = arranger.live().orElse(null);
        if (live == null && event.getCode() == KeyCode.ESCAPE && watch.watching()
                && !(event.getTarget() instanceof TextInputControl text && NumberField.takesBack(text))) {
            // Also the end of a press on a design that wasn't moved yet, so that no drag follows.
            arranger.cancel();
            heldArrows.clear();
            watch.showAll();
            event.consume();
            return;
        }
        if (live == null && !arranger.holdsDesigns()) {
            return;
        }
        KeyCode key = event.getCode();
        if (key == KeyCode.ESCAPE) {
            arranger.cancel();
            heldArrows.clear();
            event.consume();
        } else if (live == null || !live.keys()) {
            if (key.isModifierKey() && model != null) {
                arranger.modifiers(model.view(), modifiers(event));
            }
            event.consume();
        } else if (!key.isArrowKey() && key != KeyCode.SHIFT && key != KeyCode.ALT) {
            commitKeys();
        }
    }

    private void onReleaseWhileChanging(KeyEvent event) {
        if (event.getCode().isModifierKey() && model != null) {
            arranger.modifiers(model.view(), modifiers(event));
        }
    }

    private void commitKeys() {
        heldArrows.clear();
        if (arranger.live().map(Arranger.Live::keys).orElse(false)) {
            arranger.commit();
        }
    }

    /** The focus went elsewhere, so no release will come. A drag changes nothing then. */
    private void letGo() {
        spaceHeld = false;
        commitKeys();
        arranger.cancel();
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

    /** How many pictures of a watched design have arrived, for the measurement of the frame rate. */
    int sewnPictures() {
        return sewn.frames();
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
