// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * The tab "Threads": the list of parts, which takes all the height there is, and below it what changes threads and
 * their order. What is below only scrolls in a window that is too short for it.
 */
final class ThreadsTab implements SideTab {
    /** Below this height of the window the controls take less room. */
    private static final double SHORT_WINDOW = 560;
    private static final double BELOW = 72;
    private static final PseudoClass SHORT = PseudoClass.getPseudoClass("short");

    private final VBox content;

    ThreadsTab(DesignFacts facts, RecolorSection recolor, ThreadOrderSection order) {
        ThreadList list = facts.parts();
        Label none = new Label("No design is open.");
        none.getStyleClass().add("hint");
        VBox controls = new VBox(recolor.controls(), order.node(), order.why(), recolor.notes());
        controls.getStyleClass().add("thread-controls");
        ScrollPane below = ScrollAreas.whenShort(controls);
        // The buttons and the switch for the order stay in sight.
        below.setMinHeight(BELOW);
        VBox.setVgrow(list, Priority.ALWAYS);
        content = new VBox(none, list, below);
        content.sceneProperty().flatMap(Scene::heightProperty).addListener((_, _, height) -> {
            boolean small = height != null && height.doubleValue() < SHORT_WINDOW;
            recolor.compact(small);
            content.pseudoClassStateChanged(SHORT, small);
        });
        content.getStyleClass().add("threads-tab");
        content.getStylesheets().add(ThreadsTab.class.getResource("design-facts.css").toExternalForm());
        var open = Bindings.createBooleanBinding(() -> !facts.model().factsProperty().get().isEmpty(),
                facts.model().factsProperty());
        list.visibleProperty().bind(open);
        list.managedProperty().bind(open);
        below.visibleProperty().bind(open);
        below.managedProperty().bind(open);
        none.visibleProperty().bind(open.not());
        none.managedProperty().bind(open.not());
    }

    @Override
    public String title() {
        return "Threads";
    }

    @Override
    public Node content() {
        return content;
    }
}
