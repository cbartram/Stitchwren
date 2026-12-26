// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;

/**
 * The middle of the window: one still picture of the hoop with the design in it.
 */
final class HoopArea extends Region implements MenuSource {
    /** The fabric stays light in the dark theme too, so that black thread can be seen on it. */
    private static final int LIGHT_FABRIC = 0xF6F3EC;
    private static final int DARK_FABRIC = 0xCFCCC4;
    private static final double MARGIN = 0.06;
    private static final int MAX_PIXELS_PER_SIDE = 4096;

    private final DesignViewModel designs;
    private final MachineViewModel machines;
    private final ReadOnlyBooleanProperty dark;
    private final Executor background;
    private final ImageView picture = new ImageView();
    private final Label message = new Label();
    private final ReadOnlyObjectWrapper<StitchPlan> drawnPlan = new ReadOnlyObjectWrapper<>(this, "drawnPlan");
    private boolean rendering;
    private boolean stale;
    /** Whether the latest drawing of the open design failed. */
    private boolean cantDraw;

    HoopArea(DesignViewModel designs, MachineViewModel machines, ReadOnlyBooleanProperty dark, Executor background) {
        this.designs = designs;
        this.machines = machines;
        this.dark = dark;
        this.background = background;
        getStyleClass().add("hoop");
        message.getStyleClass().add("hoop-message");
        message.setWrapText(true);
        getChildren().addAll(picture, message);
        setMinSize(0, 0);
        setAccessibleText("Hoop");
        designs.planProperty().addListener(_ -> {
            cantDraw = false;
            updateMessage();
            redraw();
        });
        designs.loadingProperty().addListener(_ -> updateMessage());
        machines.machineProperty().addListener(_ -> redraw());
        dark.addListener(_ -> redraw());
        widthProperty().addListener(_ -> redraw());
        heightProperty().addListener(_ -> redraw());
        sceneProperty().addListener(_ -> redraw());
        updateMessage();
    }

    /** The plan in the picture on screen, or null when it shows no design. */
    ReadOnlyObjectProperty<StitchPlan> drawnPlanProperty() {
        return drawnPlan.getReadOnlyProperty();
    }

    @Override
    protected void layoutChildren() {
        picture.setFitWidth(getWidth());
        picture.setFitHeight(getHeight());
        double width = Math.min(getWidth() - 24, message.prefWidth(-1));
        double height = message.prefHeight(width);
        boolean centered = designs.planProperty().get() == null;
        message.resizeRelocate((getWidth() - width) / 2, centered ? getHeight() * 0.7 - height / 2 : 12, width,
                height);
    }

    private void updateMessage() {
        StitchPlan plan = designs.planProperty().get();
        String text = null;
        if (designs.loadingProperty().get()) {
            text = "Opening…";
        } else if (cantDraw) {
            text = "This design can't be shown. It may lie too far from the hoop center.";
        } else if (plan == null) {
            text = "Drop a .pes or .dst file here";
        } else if (plan.stitchCount() == 0) {
            text = "This design has no stitches.";
        }
        message.setText(text);
        message.setVisible(text != null);
        requestLayout();
    }

    /** Draws in the background, one picture at a time, and again when something changed in the meantime. */
    private void redraw() {
        if (rendering) {
            stale = true;
            return;
        }
        double scale = getScene() == null || getScene().getWindow() == null ? 1
                : getScene().getWindow().getOutputScaleX();
        int width = (int) Math.min(MAX_PIXELS_PER_SIDE, Math.round(getWidth() * scale));
        int height = (int) Math.min(MAX_PIXELS_PER_SIDE, Math.round(getHeight() * scale));
        if (width < 1 || height < 1) {
            return;
        }
        rendering = true;
        stale = false;
        StitchPlan plan = designs.planProperty().get();
        Bounds field = machines.field();
        int fabric = dark.get() ? DARK_FABRIC : LIGHT_FABRIC;
        background.execute(() -> {
            BufferedImage image = null;
            try {
                image = draw(plan == null ? new StitchPlan(List.of()) : plan, field, fabric, width, height);
            } catch (RuntimeException e) {
                // Whatever goes wrong, the next picture has to be drawn.
                System.getLogger(HoopArea.class.getName()).log(System.Logger.Level.WARNING, "Can't draw", e);
            }
            BufferedImage result = image;
            Platform.runLater(() -> finish(plan, result));
        });
    }

    private void finish(StitchPlan plan, BufferedImage image) {
        rendering = false;
        if (plan == designs.planProperty().get()) {
            cantDraw = image == null;
            picture.setImage(cantDraw ? null : toImage(image));
            updateMessage();
            drawnPlan.set(image == null ? null : plan);
        }
        if (stale || plan != designs.planProperty().get()) {
            redraw();
        }
    }

    /** Shows the whole sewing field, and more when the design reaches beyond it. */
    private static BufferedImage draw(StitchPlan plan, Bounds field, int fabric, int width, int height) {
        Bounds shown = plan.bounds().map(design -> union(field, design)).orElse(field);
        double marginX = shown.width() * MARGIN;
        double marginY = shown.height() * MARGIN;
        PixelArea area = PixelArea.fitting(new Bounds(shown.minX() - marginX, shown.minY() - marginY,
                shown.maxX() + marginX, shown.maxY() + marginY), width, height);
        return PlanRenderer.render(PreparedPlan.of(plan), area,
                new RenderOptions(fabric, Optional.of(field), false));
    }

    private static Bounds union(Bounds a, Bounds b) {
        return new Bounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()),
                Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY()));
    }

    private static WritableImage toImage(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        WritableImage result = new WritableImage(width, height);
        result.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(),
                ((DataBufferInt) image.getRaster().getDataBuffer()).getData(), 0, width);
        return result;
    }
}
