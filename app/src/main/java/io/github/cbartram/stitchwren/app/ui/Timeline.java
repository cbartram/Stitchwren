// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.timeline.Contrast;
import io.github.cbartram.stitchwren.app.timeline.TimelineLayout;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.geometry.VPos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.stage.Window;

/**
 * The bar along the bottom, with a segment for each part in sewing order, in the color of its thread. A click picks a
 * part, and with the keyboard on the bar the arrow keys, Home, End and Escape do. Below the parts is a handle that
 * says how far the design is sewn, and at the left are the buttons that play it, see {@link WatchViewModel}.
 * {@link TimelineLayout} says where each part and stitch lies.
 */
final class Timeline extends HBox implements MenuSource {
    static final double HEIGHT = 56;
    /** How narrow a segment may be while the bar has room, so that it is easy to click. */
    static final double SMALLEST = 10;
    /** A segment this narrow is all divider and no color, so it gets none. */
    private static final double DIVIDED = 6;
    /** Neighbors of one color can only be told apart by a divider, which they get down to this width. */
    private static final double DIVIDED_ALIKE = 2;
    /** Of the words at the right end. It stays the same, so that picking a part doesn't move the segments. */
    private static final double WORDS = 170;
    /** A timeline narrower than this leaves the name of the speed out. */
    private static final double NARROW = 900;

    private final Bar bar;
    private final Label name = new Label();
    private final Label count = new Label();
    private final VBox words = new VBox(name, count);
    private final Tooltip wordsTooltip = new Tooltip();
    private final DesignViewModel designs;
    private final WatchViewModel watch;
    private final PlayControls controls;
    private final Rail rail;
    private final ReadOnlyBooleanProperty nextThreadElsewhere;

    Timeline(DesignViewModel designs, WatchViewModel watch, ReadOnlyBooleanProperty nextThreadElsewhere) {
        this.watch = watch;
        this.nextThreadElsewhere = nextThreadElsewhere;
        getStyleClass().add("timeline");
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        bar = new Bar(designs, watch);
        rail = new Rail(watch);
        VBox track = new VBox(bar, rail);
        track.getStyleClass().add("timeline-track");
        HBox.setHgrow(track, Priority.ALWAYS);
        controls = new PlayControls(watch);
        controls.compactProperty().bind(widthProperty().lessThan(NARROW));
        this.designs = designs;
        count.getStyleClass().add("hint");
        words.getStyleClass().add("timeline-words");
        words.setMinWidth(WORDS);
        words.setPrefWidth(WORDS);
        words.setMaxWidth(WORDS);
        getChildren().addAll(controls, track, words);
        designs.planProperty().addListener((_, _, plan) -> show(plan));
        designs.selectedBlockProperty().addListener(_ -> {
            bar.picked();
            say();
        });
        watch.positionProperty().addListener(_ -> rail.requestLayout());
        watch.shownProperty().addListener(_ -> say());
        nextThreadElsewhere.addListener(_ -> say());
        show(designs.planProperty().get());
    }

    @Override
    public List<MenuItem> viewItems() {
        MenuItem play = new MenuItem("Play or pause sewing");
        play.setAccelerator(KeyCombination.valueOf("Shortcut+Enter"));
        play.setOnAction(_ -> watch.playOrPause());
        return List.of(play);
    }

    private void show(StitchPlan plan) {
        words.setVisible(plan != null);
        words.setManaged(plan != null);
        boolean sews = watch.stitches() > 0;
        controls.setVisible(sews);
        controls.setManaged(sews);
        rail.setVisible(sews);
        rail.setManaged(sews);
        rail.requestLayout();
        bar.show(plan == null ? List.of() : plan.blocks());
        say();
    }

    /**
     * Names the picked part at the right end, and else gives the stitches of all of them. While only a part is shown,
     * it says which stitch and thread are being sewn.
     */
    private void say() {
        StitchPlan plan = designs.planProperty().get();
        if (plan == null) {
            return;
        }
        boolean watching = watch.shown() < watch.stitches();
        int part = watching ? watch.order().partAt(watch.shown()) : designs.selectedBlockProperty().get();
        boolean some = part >= 0 && part < plan.blocks().size();
        name.setVisible(some);
        name.setManaged(some);
        name.setText(some ? (part + 1) + ". " + DesignFactsViewModel.threadName(plan.blocks().get(part).thread()) : "");
        count.setText(watching ? WatchViewModel.stitch(watch.shown()) : DesignFactsViewModel.stitches(
                some ? plan.blocks().get(part).stitchCount() : watch.stitches()));
        if (watching && nextThreadElsewhere.get()) {
            watch.order().nextThread(watch.shown())
                    .ifPresent(thread -> name.setText("Next: " + DesignFactsViewModel.threadName(thread)));
        }
        String number = some ? ThreadViews.number(plan.blocks().get(part).thread()) : "";
        wordsTooltip.setText(name.getText() + (number.isEmpty() ? "" : ", " + number) + ", " + count.getText());
        if (some) {
            Tooltip.install(words, wordsTooltip);
        } else {
            Tooltip.uninstall(words, wordsTooltip);
        }
    }

    /** The words about a part, for the tooltip and for a screen reader. */
    static String described(int index, StitchBlock block) {
        return "Part " + (index + 1) + ", " + DesignFactsViewModel.threadName(block.thread()) + ", "
                + DesignFactsViewModel.stitches(block.stitchCount());
    }

    static final class Bar extends Region {
        /** Above and below the segments, where the mark of the picked part reaches over them. */
        private static final double OVER = 5;

        private final DesignViewModel designs;
        private final Region frame = new Region();
        private final Region mark = new Region();
        private final Region focusRing = new Region();
        private final Label empty = new Label("The parts of a design show here, in sewing order.");
        private final List<Rectangle> segments = new ArrayList<>();
        /** A line where a part starts, which tells neighbors of the same color apart. */
        private final List<Rectangle> lines = new ArrayList<>();
        private final List<Text> numbers = new ArrayList<>();
        private final Tooltip tooltip = new Tooltip();
        private List<StitchBlock> blocks = List.of();
        private TimelineLayout layout = TimelineLayout.of(new int[0], 0, SMALLEST);

        private Bar(DesignViewModel designs, WatchViewModel watch) {
            this.designs = designs;
            getStyleClass().add("timeline-bar");
            frame.getStyleClass().add("timeline-frame");
            mark.getStyleClass().add("timeline-picked");
            focusRing.getStyleClass().add("timeline-focus");
            focusRing.visibleProperty().bind(focusedProperty());
            empty.getStyleClass().add("hint");
            for (Node node : List.of(frame, mark, focusRing)) {
                node.setMouseTransparent(true);
            }
            setMinWidth(0);
            setAccessibleRole(AccessibleRole.SLIDER);
            setAccessibleText("Parts in sewing order");
            addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
                if (event.getButton() == MouseButton.PRIMARY && !blocks.isEmpty()) {
                    requestFocus();
                    int part = layout.partAt(event.getX());
                    designs.select(part);
                    // While only a part of the design is shown, the picked one is seen from its start.
                    if (watch.watching()) {
                        watch.toPart(part);
                    }
                }
            });
            addEventHandler(MouseEvent.MOUSE_MOVED, event -> describeAt(event.getX()));
            addEventHandler(MouseEvent.MOUSE_ENTERED, event -> describeAt(event.getX()));
            addEventHandler(KeyEvent.KEY_PRESSED, event -> BlockList.onKey(event, designs, blocks.size()));
            // The segments start and end on whole pixels of the screen that shows them.
            sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::outputScaleXProperty)
                    .addListener(_ -> requestLayout());
        }

        /** Where the parts lie. */
        TimelineLayout lies() {
            return layout;
        }

        private void describeAt(double x) {
            int part = layout.partAt(x);
            if (part >= 0 && part < blocks.size()) {
                tooltip.setText(described(part, blocks.get(part)));
            }
        }

        private void show(List<StitchBlock> next) {
            blocks = next;
            segments.clear();
            lines.clear();
            numbers.clear();
            List<Node> children = new ArrayList<>();
            for (int i = 0; i < blocks.size(); i++) {
                ThreadColor thread = blocks.get(i).thread();
                Color fill = Color.rgb(thread.red(), thread.green(), thread.blue());
                Color contrast = Contrast.blackReadsBetter(thread.rgb()) ? Color.BLACK : Color.WHITE;
                Rectangle segment = new Rectangle(0, 0, fill);
                segment.getStyleClass().add("timeline-segment");
                segments.add(segment);
                Rectangle line = new Rectangle(0, 0, contrast);
                line.getStyleClass().add("timeline-divider");
                lines.add(line);
                Text number = new Text(Integer.toString(i + 1));
                number.setFill(contrast);
                number.setTextOrigin(VPos.CENTER);
                numbers.add(number);
            }
            segments.forEach(node -> node.setMouseTransparent(true));
            lines.forEach(node -> node.setMouseTransparent(true));
            numbers.forEach(node -> node.setMouseTransparent(true));
            children.addAll(segments);
            children.addAll(lines);
            children.addAll(numbers);
            if (blocks.isEmpty()) {
                children.add(empty);
                Tooltip.uninstall(this, tooltip);
            } else {
                children.addFirst(frame);
                children.add(mark);
                Tooltip.install(this, tooltip);
            }
            children.add(focusRing);
            getChildren().setAll(children);
            setFocusTraversable(!blocks.isEmpty());
            picked();
            requestLayout();
        }

        private void picked() {
            requestLayout();
            notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
            notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE_STRING);
        }

        @Override
        public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
            int part = designs.selectedBlockProperty().get();
            boolean some = part >= 0 && part < blocks.size();
            return switch (attribute) {
                case VALUE -> (double) (some ? part + 1 : 0);
                case MIN_VALUE -> 0.0;
                case MAX_VALUE -> (double) blocks.size();
                case VALUE_STRING -> some ? described(part, blocks.get(part)) + " of " + blocks.size() + " parts"
                        : "No part picked";
                default -> super.queryAccessibleAttribute(attribute, parameters);
            };
        }

        @Override
        protected double computePrefWidth(double height) {
            return 0;
        }

        @Override
        protected double computePrefHeight(double width) {
            return HEIGHT - 24;
        }

        @Override
        protected void layoutChildren() {
            double width = getWidth();
            double height = getHeight() - 2 * OVER;
            Window window = getScene() == null ? null : getScene().getWindow();
            layout = TimelineLayout.of(blocks.stream().mapToInt(StitchBlock::stitchCount).toArray(), width, SMALLEST)
                    .snapped(window == null ? 1 : window.getOutputScaleX());
            focusRing.resizeRelocate(-3, 1, width + 6, getHeight() - 2);
            if (blocks.isEmpty()) {
                empty.resizeRelocate(0, 0, width, getHeight());
                return;
            }
            frame.resizeRelocate(-1, OVER - 1, width + 2, height + 2);
            for (int i = 0; i < blocks.size(); i++) {
                double left = layout.start(i);
                double right = layout.end(i);
                place(segments.get(i), left, right - left, height);
                boolean alike = i > 0 && blocks.get(i).thread().rgb() == blocks.get(i - 1).thread().rgb();
                boolean divided = i > 0 && right - left >= (alike ? DIVIDED_ALIKE : DIVIDED);
                place(lines.get(i), left, divided ? 1 : 0, height);
                Text number = numbers.get(i);
                number.setVisible(number.getLayoutBounds().getWidth() + 8 <= right - left);
                number.setX(left + 4);
                number.setY(OVER + height / 2);
            }
            int part = designs.selectedBlockProperty().get();
            mark.setVisible(part >= 0 && part < blocks.size());
            if (mark.isVisible()) {
                double wide = Math.max(SMALLEST, layout.end(part) - layout.start(part));
                double left = Math.clamp((layout.start(part) + layout.end(part) - wide) / 2, 0, Math.max(0, width - wide));
                mark.resizeRelocate(left - 2, 0, wide + 4, getHeight());
            }
        }

        private static void place(Rectangle rectangle, double left, double width, double height) {
            rectangle.setX(left);
            rectangle.setY(OVER);
            rectangle.setWidth(width);
            rectangle.setHeight(height);
        }
    }
}
