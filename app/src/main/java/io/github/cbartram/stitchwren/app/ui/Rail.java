// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.timeline.TimelineLayout;
import io.github.cbartram.stitchwren.app.watch.HandleDrag;
import io.github.cbartram.stitchwren.app.watch.SewOrder;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel.Direction;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

/**
 * The line below the parts with the handle that says how far the design is sewn. A press or a drag anywhere on it
 * moves the handle there, and with the keyboard on it {@link WatchViewModel#onKey} says what the keys do. Its places
 * are those of the parts above it.
 */
final class Rail extends Region {
    static final double HEIGHT = 16;
    private static final double HANDLE = 7;

    private final WatchViewModel watch;
    private final Region track = new Region();
    private final Region sewn = new Region();
    private final Circle handle = new Circle(HANDLE);
    private final Region focusRing = new Region();
    private final HandleDrag drag = new HandleDrag();

    Rail(WatchViewModel watch) {
        this.watch = watch;
        getStyleClass().add("timeline-rail");
        track.getStyleClass().add("timeline-line");
        sewn.getStyleClass().add("timeline-sewn");
        handle.getStyleClass().add("timeline-handle");
        focusRing.getStyleClass().add("timeline-focus");
        focusRing.visibleProperty().bind(focusedProperty());
        focusRing.setMouseTransparent(true);
        getChildren().addAll(track, sewn, handle, focusRing);
        setMinSize(0, HEIGHT);
        setPrefSize(0, HEIGHT);
        setFocusTraversable(true);
        setAccessibleRole(AccessibleRole.SLIDER);
        setAccessibleText("How far the design is sewn");
        Tooltip.install(this, new Tooltip("Drag to see the design sewn stitch by stitch. Hold Shift to move finely, "
                + "one stitch for each pixel. Space plays it."));
        addEventHandler(MouseEvent.MOUSE_PRESSED, this::onMouse);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, this::onMouse);
        addEventHandler(MouseEvent.MOUSE_RELEASED, _ -> {
            drag.release();
            watch.rest();
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (!event.isShortcutDown() && !event.isAltDown() && watch.onKey(event.getCode(), event.isShiftDown())) {
                event.consume();
            }
        });
        watch.restingProperty().addListener(_ -> {
            notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
            notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE_STRING);
        });
        // While playing, only a change of thread is said.
        watch.saidProperty().addListener((_, _, said) -> {
            if (!said.isEmpty()) {
                notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE_STRING);
            }
        });
    }

    private void onMouse(MouseEvent event) {
        if (event.isPrimaryButtonDown()) {
            requestFocus();
            watch.dragTo(drag.to(event.getX(), event.isShiftDown(), watch.position(), watch.stitches(),
                    () -> places().positionAt(event.getX())));
        }
    }

    private TimelineLayout places() {
        double scale = getScene() == null || getScene().getWindow() == null ? 1
                : getScene().getWindow().getOutputScaleX();
        return TimelineLayout.of(watch.counts(), getWidth(), Timeline.SMALLEST).snapped(scale);
    }

    @Override
    protected void layoutChildren() {
        double middle = getHeight() / 2;
        double place = places().placeOfPosition(watch.position());
        track.resizeRelocate(0, middle - 2, getWidth(), 4);
        sewn.resizeRelocate(0, middle - 2, place, 4);
        handle.setCenterX(place);
        handle.setCenterY(middle);
        focusRing.resizeRelocate(-HANDLE - 2, middle - HANDLE - 2, getWidth() + 2 * HANDLE + 4, 2 * HANDLE + 4);
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        int resting = watch.restingProperty().get();
        return switch (attribute) {
            case VALUE -> (double) resting;
            case MIN_VALUE -> 0.0;
            case MAX_VALUE -> (double) watch.stitches();
            case VALUE_STRING -> watch.direction() == Direction.STOPPED || watch.saidProperty().get().isEmpty()
                    ? described(resting) : watch.saidProperty().get();
            default -> super.queryAccessibleAttribute(attribute, parameters);
        };
    }

    private String described(int position) {
        SewOrder order = watch.order();
        if (order == null || order.stitches() == 0) {
            return "No stitches";
        }
        return WatchViewModel.stitch(position) + " of " + order.stitches() + ", "
                + DesignFactsViewModel.threadName(order.thread(order.partAt(position)));
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
        if (action == AccessibleAction.INCREMENT) {
            watch.moveTo(watch.position() + 1);
        } else if (action == AccessibleAction.DECREMENT) {
            watch.moveTo(watch.position() - 1);
        } else {
            super.executeAccessibleAction(action, parameters);
        }
    }
}
