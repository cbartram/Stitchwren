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
    /** The most objects, and stitches of all of them together, that a project file keeps. */
    public static final int MOST_OBJECTS = 500;
    public static final long MOST_STITCHES = 10_000_000;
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
        return add(file, source, Transform.IDENTITY);
    }

    /** Like {@link #add(SourceFile, StitchPlan)}, with the design at another place than its file puts it. */
    public Document add(SourceFile file, StitchPlan source, Transform transform) {
        return added(new ImportedDesign(new ObjectId(lastId + 1), file, source, transform, Map.of()));
    }

    /**
     * This document with one of its designs a second time, sewn after the others, with the next number. It shares the
     * file and has the same threads and transform. An object that isn't there changes nothing.
     */
    public Document copy(ObjectId id) {
        return object(id).map(object -> switch (object) {
            case ImportedDesign design -> added(new ImportedDesign(new ObjectId(lastId + 1), design.file(),
                    design.source(), design.transform(), design.threads()));
        }).orElse(this);
    }

    public Optional<DesignObject> object(ObjectId id) {
        return objects.stream().filter(object -> object.id().equals(id)).findFirst();
    }

    /** This document with another state of one of its objects. An object that isn't there changes nothing. */
    public Document with(DesignObject changed) {
        List<DesignObject> next = objects.stream()
                .map(object -> object.id().equals(changed.id()) ? changed : object)
                .toList();
        boolean moved = object(changed.id())
                .filter(object -> !object.transform().equals(changed.transform()))
                .isPresent();
        return new Document(next, moved ? keptFixes(false) : fixes, fewerThreadChanges, lastId);
    }

    /**
     * This document with other transforms for some of its objects. Numbers of objects that aren't there change
     * nothing.
     */
    public Document withTransforms(Map<ObjectId, Transform> transforms) {
        Document result = this;
        for (DesignObject object : objects) {
            Transform next = transforms.get(object.id());
            if (next != null) {
                result = result.with(switch (object) {
                    case ImportedDesign design -> design.withTransform(next);
                });
            }
        }
        return result;
    }

    /** This document without one of its objects. An object that isn't there changes nothing. */
    public Document without(ObjectId id) {
        if (object(id).isEmpty()) {
            return this;
        }
        List<DesignObject> next = objects.stream().filter(object -> !object.id().equals(id)).toList();
        return new Document(next, keptFixes(true), fewerThreadChanges, lastId);
    }

    /**
     * This document with an object at another place in the sewing order, counted from 0. A place past an end is that
     * end. An object that isn't there changes nothing.
     */
    public Document moved(ObjectId id, int place) {
        Optional<DesignObject> moving = object(id);
        if (moving.isEmpty()) {
            return this;
        }
        List<DesignObject> next = new ArrayList<>(objects);
        next.remove(moving.get());
        next.add(Math.clamp(place, 0, next.size()), moving.get());
        return next.equals(objects)
                ? this
                : new Document(next, fixes.stream().filter(fix -> !(fix instanceof Correction.JoinSameThread)).toList(),
                        fewerThreadChanges, lastId);
    }

    private Document added(DesignObject object) {
        List<DesignObject> next = new ArrayList<>(objects);
        next.add(object);
        return new Document(next, keptFixes(true), fewerThreadChanges, lastId + 1);
    }

    /**
     * The fixes that still hold when the designs are others or sit elsewhere. Fitting the plan into the field would put it back into the
     * middle, and hide that it is outside. Joining parts would reach a design that nobody asked it for, and could take
     * away a stop that it needs.
     *
     * @param joinGoes whether joining goes too
     */
    private List<Correction> keptFixes(boolean joinGoes) {
        return fixes.stream()
                .filter(fix -> !(fix instanceof Correction.FitInField
                        || joinGoes && fix instanceof Correction.JoinSameThread))
                .toList();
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
