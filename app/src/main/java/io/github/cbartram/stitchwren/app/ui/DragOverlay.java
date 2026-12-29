// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.Motion;
import io.github.cbartram.stitchwren.app.hoop.DragLayers;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.transform.Affine;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;

/**
 * The pictures of a drag on top of the tiles. They are drawn in the background, one request at a time, and the newest
 * one after it, and they come up all at once. They stay after the drag until the tiles show the same.
 */
final class DragOverlay extends Group {
    /** A picture and whether it goes with the drag. */
    private record Shown(ImageView view, boolean moves) {
    }

    private record Drawn(DragLayers.Request request, List<DragLayers.Layer> layers, List<Image> images) {
    }

    private final Runnable onDrawn;
    private final Affine follow = new Affine();
    private final List<Shown> views = new ArrayList<>();
    private ExecutorService background;
    private DragLayers.Request wanted;
    /** The request that is being drawn, or null. */
    private DragLayers.Request inWork;
    /** A request whose drawing failed, which isn't tried again. */
    private DragLayers.Request failed;
    private Drawn drawn;
    private Drawn shown;
    private double ratio = 1;

    DragOverlay(Runnable onDrawn) {
        this.onDrawn = onDrawn;
        getTransforms().add(follow);
        setMouseTransparent(true);
        setManaged(false);
    }

    /** Draws the pictures of a request, unless they are there or on their way. */
    void prepare(DragLayers.Request request) {
        if (drawn != null && drawn.request().equals(request) || request.equals(inWork) || request.equals(failed)) {
            wanted = null;
            return;
        }
        wanted = request;
        if (inWork == null) {
            draw();
        }
    }

    /**
     * Puts the drawn pictures on screen when they are those of this request. Once they are up, pictures of the same
     * designs from another view also do, because {@link #follow} puts them where they belong.
     *
     * @return whether the pictures on screen are those of this request
     */
    boolean show(DragLayers.Request request, double screenScale) {
        boolean up = shown != null && sameContent(shown.request(), request);
        if (drawn == null || !(drawn.request().equals(request) || up && sameContent(drawn.request(), request))) {
            return up;
        }
        if (shown != drawn) {
            shown = drawn;
            ratio = screenScale;
            views.clear();
            getChildren().clear();
            for (int i = 0; i < shown.layers().size(); i++) {
                DragLayers.Layer layer = shown.layers().get(i);
                ImageView view = new ImageView(shown.images().get(i));
                view.setX(layer.left() / ratio);
                view.setY(layer.top() / ratio);
                view.setFitWidth(layer.width() / ratio);
                view.setFitHeight(layer.height() / ratio);
                views.add(new Shown(view, layer.moves()));
                getChildren().add(view);
            }
        }
        return true;
    }

    /** Lets go of the drawn pictures that aren't on screen, and of the designs that they are of. */
    void forget() {
        drawn = null;
        wanted = null;
    }

    boolean showsPictures() {
        return shown != null;
    }

    void hide() {
        shown = null;
        views.clear();
        getChildren().clear();
    }

    /** Moves the pictures of the dragged designs. */
    void move(Motion motion) {
        if (shown == null) {
            return;
        }
        DragLayers.Request request = shown.request();
        double scale = request.scale() / ratio;
        double originX = Math.rint(request.width() / 2.0 - request.centerX() * request.scale()) / ratio;
        double originY = Math.rint(request.height() / 2.0 - request.centerY() * request.scale()) / ratio;
        double fromX = originX + motion.from().x() * scale;
        double fromY = originY + motion.from().y() * scale;
        double toX = originX + motion.to().x() * scale;
        double toY = originY + motion.to().y() * scale;
        for (Shown each : views) {
            if (!each.moves()) {
                continue;
            }
            if (motion.scale() == 1 && motion.degrees() == 0) {
                // Whole device pixels keep a picture that only moves as sharp as it was drawn.
                each.view().getTransforms().setAll(new Translate(Math.rint((toX - fromX) * ratio) / ratio,
                        Math.rint((toY - fromY) * ratio) / ratio));
            } else {
                each.view().getTransforms().setAll(new Translate(toX, toY), new Rotate(motion.degrees()),
                        new Scale(motion.scale(), motion.scale()), new Translate(-fromX, -fromY));
            }
        }
    }

    /** Keeps the pictures on the hoop when the view moved or zoomed since they were drawn. */
    void follow(HoopView view) {
        if (shown == null) {
            return;
        }
        DragLayers.Request request = shown.request();
        double stretch = view.scale() * ratio / request.scale();
        double x = Math.rint(request.width() / 2.0 - view.centerX() * view.scale() * ratio)
                - stretch * Math.rint(request.width() / 2.0 - request.centerX() * request.scale());
        double y = Math.rint(request.height() / 2.0 - view.centerY() * view.scale() * ratio)
                - stretch * Math.rint(request.height() / 2.0 - request.centerY() * request.scale());
        follow.setToTransform(stretch, 0, x / ratio, 0, stretch, y / ratio);
    }

    /** Stops the background thread. */
    void close() {
        hide();
        drawn = null;
        wanted = null;
        inWork = null;
        if (background != null) {
            background.shutdownNow();
            background = null;
        }
    }

    private static boolean sameContent(DragLayers.Request a, DragLayers.Request b) {
        return a.width() == b.width() && a.height() == b.height() && a.fabric() == b.fabric() && a.selected() == b.selected()
                && a.moving().equals(b.moving()) && a.field().equals(b.field()) && a.document().equals(b.document());
    }

    private void draw() {
        if (background == null) {
            background = Executors.newSingleThreadExecutor(
                    Thread.ofPlatform().daemon().name("drag pictures").factory());
        }
        DragLayers.Request request = wanted;
        ExecutorService at = background;
        wanted = null;
        inWork = request;
        background.execute(() -> {
            List<DragLayers.Layer> layers = null;
            try {
                layers = DragLayers.draw(request);
            } catch (RuntimeException | Error e) {
                // The frames still move, and the picture follows when the drag ends.
                System.getLogger(DragOverlay.class.getName())
                        .log(System.Logger.Level.ERROR, "Drawing for a drag failed", e);
            }
            List<DragLayers.Layer> made = layers;
            Platform.runLater(() -> {
                if (at != background) {
                    return;
                }
                inWork = null;
                if (made == null) {
                    failed = request;
                } else {
                    drawn = new Drawn(request, made, made.stream().map(layer -> HoopArea.toImage(layer.image()))
                            .toList());
                }
                if (wanted != null) {
                    draw();
                }
                onDrawn.run();
            });
        });
    }
}
