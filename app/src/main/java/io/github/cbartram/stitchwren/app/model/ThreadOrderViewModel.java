// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.Stops;
import java.util.concurrent.Executor;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

/**
 * How many thread changes another order of sewing saves for the open design, whether it is in use or not.
 */
public final class ThreadOrderViewModel {
    private final DesignViewModel designs;
    private final Executor background;
    private final Executor userInterface;
    private final ReadOnlyStringWrapper savings = new ReadOnlyStringWrapper(this, "savings", "");
    private final ReadOnlyBooleanWrapper on = new ReadOnlyBooleanWrapper(this, "on");
    private final ReadOnlyBooleanWrapper keepsStops = new ReadOnlyBooleanWrapper(this, "keepsStops");
    /** What the order was counted to save, such as "3 of 9": empty when nothing, and null while that isn't known. */
    private String counted;
    /** The document that the savings are about, or are being worked out for. */
    private Document asked;
    /** Read in the background to skip a count that nobody waits for anymore. */
    private volatile long latest;

    /**
     * @param background    runs the comparing of the two orders
     * @param userInterface runs what changes the properties
     */
    public ThreadOrderViewModel(DesignViewModel designs, Executor background, Executor userInterface) {
        this.designs = designs;
        this.background = background;
        this.userInterface = userInterface;
        // Not change listeners: a new order that saves nothing gives an equal plan, which they would pass over.
        InvalidationListener changed = _ -> update();
        designs.documentProperty().addListener(changed);
        designs.planProperty().addListener(changed);
        designs.workingProperty().addListener(changed);
        // What another design saves is not said for a moment about this one.
        designs.designProperty().addListener(_ -> {
            designs.designProperty().get();
            asked = null;
            latest++;
            tell(null);
        });
        update();
    }

    /**
     * What the order saves, such as "Saves 3 of 9 thread changes", or would save while it is off. When it saves none,
     * it says so while the order is in use, and is empty otherwise.
     */
    public ReadOnlyStringProperty savingsProperty() {
        return savings.getReadOnlyProperty();
    }

    /** Whether the parts are sewn in that order. */
    public ReadOnlyBooleanProperty onProperty() {
        return on.getReadOnlyProperty();
    }

    /** Whether the order keeps stops that may be there on purpose. */
    public ReadOnlyBooleanProperty keepsStopsProperty() {
        return keepsStops.getReadOnlyProperty();
    }

    public void set(boolean fewer) {
        designs.setFewerThreadChanges(fewer);
    }

    private void update() {
        Document document = designs.documentProperty().get();
        on.set(document.fewerThreadChanges());
        keepsStops.set(Stops.kept(document));
        tell(counted);
        designs.planProperty().get();
        designs.workingProperty().get();
        Document other = document.withFewerThreadChanges(false);
        // Only the switch changed, so what it saves stays the same.
        if (other.equals(asked)) {
            return;
        }
        // The text stays until the new one is there, so that the section doesn't come and go with every change.
        if (!designs.planIsCurrent()) {
            return;
        }
        asked = other;
        long request = ++latest;
        background.execute(() -> {
            if (request != latest) {
                return;
            }
            String text = describe(other);
            userInterface.execute(() -> {
                if (request == latest) {
                    tell(text);
                }
            });
        });
    }

    private void tell(String next) {
        counted = next;
        boolean nothing = next != null && next.isEmpty() && on.get();
        String verb = on.get() ? "Saves " : "Would save ";
        savings.set(nothing ? "Saves no thread changes right now"
                : next == null || next.isEmpty() ? "" : verb + next);
    }

    private static String describe(Document first) {
        try {
            int changes = PlanChain.run(first).plan().threadChanges();
            int saved = changes - PlanChain.run(first.withFewerThreadChanges(true)).plan().threadChanges();
            return saved <= 0 ? "" : saved + " of " + changes
                    + (changes == 1 ? " thread change" : " thread changes");
        } catch (RuntimeException | Error e) {
            System.getLogger(ThreadOrderViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Counting the thread changes failed", e);
            return "";
        }
    }
}
