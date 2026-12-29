// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.Stops;
import java.util.concurrent.Executor;
import java.util.List;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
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
    private final ReadOnlyIntegerWrapper wouldSave = new ReadOnlyIntegerWrapper(this, "wouldSave");
    private final ReadOnlyBooleanWrapper reordersDesigns = new ReadOnlyBooleanWrapper(this, "reordersDesigns");
    /** What the order was counted to save, or null while that isn't known. */
    private Savings counted;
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

    /**
     * How many thread changes the order would save now. 0 while it is in use, and while that isn't known yet.
     */
    public ReadOnlyIntegerProperty wouldSaveProperty() {
        return wouldSave.getReadOnlyProperty();
    }

    /** Whether the designs of the shown plan are sewn in another order than the one of the document. */
    public ReadOnlyBooleanProperty reordersDesignsProperty() {
        return reordersDesigns.getReadOnlyProperty();
    }

    public void set(boolean fewer) {
        designs.setFewerThreadChanges(fewer);
    }

    private void update() {
        Document document = designs.documentProperty().get();
        on.set(document.fewerThreadChanges());
        keepsStops.set(Stops.kept(document));
        tell(counted);
        if (designs.planIsCurrent()) {
            reordersDesigns.set(document.fewerThreadChanges() && reorders(document));
        } else if (!document.fewerThreadChanges()) {
            reordersDesigns.set(false);
        }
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
            Savings found = count(other);
            userInterface.execute(() -> {
                if (request == latest) {
                    tell(found);
                }
            });
        });
    }

    /** Whether a part of a design is sewn after one of a design that comes later in the document. */
    private boolean reorders(Document document) {
        List<ObjectId> order = document.objects().stream().map(DesignObject::id).toList();
        int latestPlace = 0;
        for (int block = 0; block < designs.planProperty().get().blocks().size(); block++) {
            for (ObjectId design : designs.designsOf(block)) {
                int place = order.indexOf(design);
                if (place < latestPlace) {
                    return true;
                }
                latestPlace = place;
            }
        }
        return false;
    }

    private void tell(Savings next) {
        counted = next;
        int saved = next == null ? 0 : next.saved();
        wouldSave.set(on.get() ? 0 : saved);
        if (next == null || saved == 0) {
            savings.set(next != null && on.get() ? "Saves no thread changes right now" : "");
        } else {
            savings.set((on.get() ? "Saves " : "Would save ") + saved + " of " + next.changes()
                    + (next.changes() == 1 ? " thread change" : " thread changes"));
        }
    }

    private static Savings count(Document first) {
        try {
            int changes = PlanChain.run(first).plan().threadChanges();
            int saved = changes - PlanChain.run(first.withFewerThreadChanges(true)).plan().threadChanges();
            return new Savings(Math.max(0, saved), changes);
        } catch (RuntimeException | Error e) {
            System.getLogger(ThreadOrderViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Counting the thread changes failed", e);
            return new Savings(0, 0);
        }
    }

    private record Savings(int saved, int changes) {
    }
}
