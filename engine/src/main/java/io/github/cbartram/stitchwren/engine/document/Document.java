// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a person edits. It never changes: every edit gives a new document. {@link PlanChain} works out its stitches.
 *
 * <p>Two documents are equal when they hold the same objects and fixes, and agree on the order of sewing.
 * {@code lastId} doesn't count.
 *
 * @param objects            in sewing order
 * @param fixes              the fixes that were applied to the whole plan, in their order
 * @param fewerThreadChanges whether the parts may be sewn in another order, so that the thread is changed less often
 * @param lastId             the highest number that an object ever got, so that no number is given out twice
 */
public record Document(List<DesignObject> objects, List<Correction> fixes, boolean fewerThreadChanges, int lastId) {
    public static final Document EMPTY = new Document(List.of(), List.of(), false, 0);

    public Document {
        objects = List.copyOf(objects);
        fixes = List.copyOf(fixes);
        long ids = objects.stream().map(DesignObject::id).distinct().count();
        if (ids != objects.size() || objects.stream()
                .anyMatch(object -> object.id().equals(ObjectId.NONE) || object.id().value() > lastId)) {
            throw new IllegalArgumentException("Every object needs a number of its own, up to " + lastId);
        }
    }

    /** This document with a design as it was read, sewn after the others, with the next number. */
    public Document add(SourceFile file, StitchPlan source) {
        List<DesignObject> next = new ArrayList<>(objects);
        next.add(new ImportedDesign(new ObjectId(lastId + 1), file, source, Transform.IDENTITY, Map.of()));
        return new Document(next, fixes, fewerThreadChanges, lastId + 1);
    }

    public Optional<DesignObject> object(ObjectId id) {
        return objects.stream().filter(object -> object.id().equals(id)).findFirst();
    }

    /** This document with another state of one of its objects. An object that isn't there changes nothing. */
    public Document with(DesignObject changed) {
        List<DesignObject> next = objects.stream()
                .map(object -> object.id().equals(changed.id()) ? changed : object)
                .toList();
        return new Document(next, fixes, fewerThreadChanges, lastId);
    }

    public Document without(ObjectId id) {
        List<DesignObject> next = objects.stream().filter(object -> !object.id().equals(id)).toList();
        return new Document(next, fixes, fewerThreadChanges, lastId);
    }

    public Document withFixes(List<Correction> next) {
        return new Document(objects, next, fewerThreadChanges, lastId);
    }

    public Document withFewerThreadChanges(boolean next) {
        return new Document(objects, fixes, next, lastId);
    }

    /**
     * What an older state of this document holds, as undo wants it. The numbers that were given out since then stay
     * taken.
     */
    public Document backTo(Document older) {
        return new Document(older.objects, older.fixes, older.fewerThreadChanges, Math.max(lastId, older.lastId));
    }

    @Override
    public boolean equals(Object other) {
        return other == this || other instanceof Document document && objects.equals(document.objects)
                && fixes.equals(document.fixes) && fewerThreadChanges == document.fewerThreadChanges;
    }

    @Override
    public int hashCode() {
        return Objects.hash(objects, fixes, fewerThreadChanges);
    }
}
