// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.engine.arrange.Outline;
import io.github.cbartram.stitchwren.engine.arrange.Placed;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * Where the designs of the layout are, for arranging them. The {@link Outline} of a design goes through all of its
 * stitches, so it is worked out once, in the background, and one design at a time. Copies share it. It is kept for as
 * long as something holds the stitches, such as a step of the history, so that undo finds it again, and it goes after
 * the design is gone for good.
 *
 * <p>All methods are for the user interface thread.
 */
public final class Outlines {
    /**
     * A design and where it is shown.
     *
     * @param id     the number of the design in the document
     * @param placed its shape and transform
     */
    public record Item(ObjectId id, Placed placed) {
    }

    /**
     * The designs of the layout as arranging sees them.
     *
     * @param items   the designs with an outline, in sewing order. A design that sews nothing is never in it
     * @param waiting the designs whose outline is still being worked out
     * @param refit   while a fix has fitted the plan into the field, the transforms that put every design where it is
     *                shown, and empty otherwise. The items already have them
     * @param fitted  for the same designs, the area that the fitted plan sews of each. A transform can write a step of
     *                0.1 mm beside it
     */
    public record Arrangement(List<Item> items, Set<ObjectId> waiting, Map<ObjectId, Transform> refit,
                              Map<ObjectId, Bounds> fitted) {
        public static final Arrangement EMPTY = new Arrangement(List.of(), Set.of(), Map.of(), Map.of());

        /** The area around these designs as a file holds it. It is the size that is shown. */
        public Bounds written(List<Item> designs) {
            return designs.stream()
                    .map(item -> fitted.containsKey(item.id()) ? fitted.get(item.id()) : item.placed().bounds())
                    .reduce(Outlines::union)
                    .orElseThrow();
        }

        public Optional<Placed> of(ObjectId design) {
            return items.stream().filter(item -> item.id().equals(design)).map(Item::placed).findFirst();
        }

        /** Those of these designs that have an outline, in sewing order. */
        public List<Item> among(Collection<ObjectId> designs) {
            return items.stream().filter(item -> designs.contains(item.id())).toList();
        }

        /** All designs but these, in sewing order. */
        public List<Item> without(Collection<ObjectId> designs) {
            return items.stream().filter(item -> !designs.contains(item.id())).toList();
        }

        /** Whether none of these designs waits for its outline. */
        public boolean ready(Collection<ObjectId> designs) {
            return designs.stream().noneMatch(waiting::contains);
        }

        /**
         * The transforms to give to the document for a change. Changing a transform takes back the fix that fitted the
         * plan into the field, so the other designs get the transforms that keep them where they are shown.
         */
        public Map<ObjectId, Transform> keeping(Map<ObjectId, Transform> changes) {
            Map<ObjectId, Transform> all = new LinkedHashMap<>(refit);
            all.putAll(changes);
            return all;
        }
    }

    /** Stands for a source by identity, without holding on to it. */
    private static final class Source extends WeakReference<StitchPlan> {
        private final int hash;

        private Source(StitchPlan plan, ReferenceQueue<StitchPlan> gone) {
            super(plan, gone);
            hash = System.identityHashCode(plan);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Source source && get() != null && get() == source.get();
        }
    }

    private final DesignViewModel designs;
    private final Executor background;
    private final Executor userInterface;
    private final ReferenceQueue<StitchPlan> gone = new ReferenceQueue<>();
    /** Empty for stitches that sew nothing, or whose outline couldn't be worked out. */
    private final Map<Source, Optional<Outline>> known = new HashMap<>();
    private final ReadOnlyObjectWrapper<Arrangement> arrangement =
            new ReadOnlyObjectWrapper<>(this, "arrangement", Arrangement.EMPTY);
    private boolean working;

    public Outlines(DesignViewModel designs) {
        this(designs, Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("outlines").factory()),
                Platform::runLater);
    }

    public Outlines(DesignViewModel designs, Executor background, Executor userInterface) {
        this.designs = designs;
        this.background = background;
        this.userInterface = userInterface;
        designs.documentProperty().addListener(_ -> update());
        designs.planProperty().addListener(_ -> update());
        designs.workingProperty().addListener(_ -> update());
        update();
    }

    public ReadOnlyObjectProperty<Arrangement> arrangementProperty() {
        return arrangement.getReadOnlyProperty();
    }

    public Arrangement arrangement() {
        return arrangement.get();
    }

    /** How many outlines are kept, for tests. */
    int size() {
        forget();
        return known.size();
    }

    private void update() {
        forget();
        // Read, so that each of them reports its next change too.
        designs.planProperty().get();
        designs.workingProperty().get();
        Document document = designs.documentProperty().get();
        List<Item> items = new ArrayList<>();
        Set<ObjectId> waiting = new LinkedHashSet<>();
        StitchPlan next = null;
        // Where the designs are shown is needed at once while a fix has fitted the plan into the field, because
        // changing the layout takes the fix back.
        boolean fitted = document.fixes().stream().anyMatch(Correction.FitInField.class::isInstance);
        for (DesignObject object : document.objects()) {
            StitchPlan source = switch (object) {
                case ImportedDesign imported -> imported.source();
            };
            Optional<Outline> outline = known.get(new Source(source, null));
            if (outline == null && fitted) {
                outline = outlineOf(source);
                known.put(new Source(source, gone), outline);
            }
            if (outline == null) {
                waiting.add(object.id());
                next = next == null ? source : next;
            } else if (outline.isPresent()) {
                items.add(new Item(object.id(), new Placed(outline.get(), object.transform())));
            }
        }
        Refit refit = waiting.isEmpty() ? refit(document, items) : Refit.NONE;
        if (!refit.transforms().isEmpty()) {
            items.replaceAll(item -> new Item(item.id(), item.placed().with(refit.transforms().get(item.id()))));
        }
        arrangement.set(new Arrangement(List.copyOf(items), Collections.unmodifiableSet(waiting),
                refit.transforms(), refit.written()));
        if (next != null && !working) {
            workOut(next);
        }
    }

    private void workOut(StitchPlan source) {
        working = true;
        background.execute(() -> {
            Optional<Outline> made = outlineOf(source);
            userInterface.execute(() -> {
                working = false;
                known.put(new Source(source, gone), made);
                update();
            });
        });
    }

    private static Optional<Outline> outlineOf(StitchPlan source) {
        try {
            return Outline.of(source);
        } catch (RuntimeException | Error e) {
            System.getLogger(Outlines.class.getName())
                    .log(System.Logger.Level.ERROR, "Working out an outline failed", e);
            return Optional.empty();
        }
    }

    private void forget() {
        for (Reference<? extends StitchPlan> source = gone.poll(); source != null; source = gone.poll()) {
            known.remove(source);
        }
    }

    /**
     * The fix that fits a plan into the field moves and shrinks what the transforms make. Frames and handles belong on
     * the picture, so this finds the transforms that make the fitted plan without the fix. The fix itself is asked how
     * much it shrinks, with a plan of nothing but the corners of the areas of the designs, which is all it looks at.
     * The corners of each design go through it too, which gives the area that is written of each.
     */
    private Refit refit(Document document, List<Item> items) {
        if (items.isEmpty() || !designs.planIsCurrent()) {
            return Refit.NONE;
        }
        Bounds before = items.stream().map(item -> item.placed().bounds()).reduce(Outlines::union).orElseThrow();
        Bounds reach = items.stream()
                .map(item -> item.placed().outline().reach(item.placed().transform()))
                .reduce(Outlines::union)
                .orElseThrow();
        StitchPlan plan = corners(before, reach, items);
        double factor = 1;
        Field field = null;
        for (Correction fix : document.fixes()) {
            if (fix instanceof Correction.FitInField fit) {
                Optional<HoopFit.Fitted> fitted = HoopFit.fit(plan, fit.widthMm(), fit.heightMm());
                if (fitted.isPresent()) {
                    plan = fitted.get().plan();
                    factor *= fitted.get().scale();
                    field = new Field(fit.widthMm(), fit.heightMm());
                }
            }
        }
        if (field == null) {
            return Refit.NONE;
        }
        Bounds after = plan.bounds().orElseThrow();
        // Two for the area around all, and then two for each design.
        List<Point> corners = plan.blocks().getFirst().commands().stream()
                .filter(Command.Stitch.class::isInstance)
                .map(command -> ((Command.Stitch) command).to())
                .toList();
        Map<ObjectId, Bounds> written = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            Point least = corners.get(2 * i + 2);
            Point most = corners.get(2 * i + 3);
            written.put(items.get(i).id(), new Bounds(least.x(), least.y(), most.x(), most.y()));
        }
        double fromX = before.center().x() - after.center().x() / factor;
        double fromY = before.center().y() - after.center().y() / factor;
        Map<ObjectId, Transform> result = new LinkedHashMap<>();
        for (Item item : items) {
            Transform now = item.placed().transform();
            Point middle = middle(item.placed().outline());
            double x = factor * (middle.x() + now.x() - fromX) - middle.x();
            double y = factor * (middle.y() + now.y() - fromY) - middle.y();
            Transform next = new Transform(Math.round(x * 1000), Math.round(y * 1000), now.milliDegrees(),
                    now.mirrored(), Math.clamp(Math.rint(now.scale() * factor * 1e6) / 1e6,
                            Transform.MIN_SCALE, Transform.MAX_SCALE));
            result.put(item.id(), inside(item.placed().outline(), next, field));
        }
        return new Refit(result, written);
    }

    /** What a fix that fits the plan does to the designs. */
    private record Refit(Map<ObjectId, Transform> transforms, Map<ObjectId, Bounds> written) {
        private static final Refit NONE = new Refit(Map.of(), Map.of());
    }

    private static StitchPlan corners(Bounds sewn, Bounds reach, List<Item> items) {
        List<Command> commands = new ArrayList<>(List.of(
                new Command.Jump(new Point(reach.minX(), reach.minY())),
                new Command.Jump(new Point(reach.maxX(), reach.maxY())),
                new Command.Stitch(new Point(sewn.minX(), sewn.minY())),
                new Command.Stitch(new Point(sewn.maxX(), sewn.maxY()))));
        for (Item item : items) {
            Bounds own = item.placed().bounds();
            commands.add(new Command.Stitch(new Point(own.minX(), own.minY())));
            commands.add(new Command.Stitch(new Point(own.maxX(), own.maxY())));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "", "", ""), commands)));
    }

    /**
     * The transform, or when rounding to the steps of a file puts the design a step outside of the field, the closest
     * one that rounds towards the inside.
     */
    private static Transform inside(Outline outline, Transform transform, Field field) {
        Transform result = transform;
        Bounds limit = field.bounds();
        for (int tries = 0; tries < 20 && !outline.inside(result, field); tries++) {
            Bounds reach = outline.reach(result);
            if (reach.width() > limit.width() || reach.height() > limit.height()) {
                double less = Math.min(limit.width() / reach.width(), limit.height() / reach.height());
                result = result.scaledTo(Math.max(Transform.MIN_SCALE,
                        (Math.floor(result.scale() * less * 1e6) - 1) / 1e6));
            } else {
                result = result.movedBy(towards(reach.minX(), reach.maxX(), limit.minX(), limit.maxX()),
                        towards(reach.minY(), reach.maxY(), limit.minY(), limit.maxY()));
            }
        }
        return result;
    }

    /** One step of 0.1 mm back into the limits, or none. */
    private static double towards(double min, double max, double lowest, double highest) {
        return min < lowest ? 0.1 : max > highest ? -0.1 : 0;
    }

    /** What a design turns and scales around: the middle of what it sews as read, on a step of 0.1 mm. */
    static Point middle(Outline outline) {
        Point center = outline.bounds(Transform.IDENTITY).center();
        return new Point(Math.rint(center.x() * 10) / 10, Math.rint(center.y() * 10) / 10);
    }

    private static Bounds union(Bounds a, Bounds b) {
        return new Bounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()),
                Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY()));
    }
}
