// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.ScaleText;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Align;
import io.github.cbartram.stitchwren.engine.arrange.Alignment;
import io.github.cbartram.stitchwren.engine.arrange.Axis;
import io.github.cbartram.stitchwren.engine.arrange.Density;
import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.engine.arrange.FitToHoop;
import io.github.cbartram.stitchwren.engine.arrange.FreePlace;
import io.github.cbartram.stitchwren.engine.arrange.Placed;
import io.github.cbartram.stitchwren.engine.arrange.Reference;
import io.github.cbartram.stitchwren.engine.arrange.TypedValues;
import io.github.cbartram.stitchwren.engine.arrange.Values;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * Arranging the picked designs by numbers and buttons: what is shown, which actions can do something and why not, and
 * what a typed text does. Every method is for the user interface thread.
 */
public final class ArrangeViewModel {
    private static final String PICK = "Pick a design first.";
    private static final String MEASURING = "Still measuring the design.";
    private static final double STEP_MM = 0.1;
    private static final double STEP_INCHES = 0.01;
    private static final double STEP_DEGREES = 1;
    private static final int LARGE = 10;
    /** A change that is smaller than a step of the file is none. */
    private static final double SAME_MM = 0.05;

    /** A number of the picked design. */
    public enum Measure {
        ACROSS("Across"), DOWN("Down"), WIDTH("Width"), HEIGHT("Height"), ANGLE("Angle");

        private final String title;

        Measure(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    /** What the buttons and menu entries do. */
    public enum Action {
        TURN("Turn by 90 degrees", "Turn design"),
        MIRROR_ACROSS("Mirror left to right", "Mirror design"),
        MIRROR_DOWN("Mirror top to bottom", "Mirror design"),
        DUPLICATE("Duplicate", "Copy design"),
        TAKE_OUT("Take out", "Take out design"),
        CENTER("Center in the hoop", "Center design"),
        FIT("Fit to the hoop", "Fit to the hoop"),
        LEFT("Line up the left edges", "Line up designs"),
        MIDDLE_ACROSS("Line up the middles from left to right", "Line up designs"),
        RIGHT("Line up the right edges", "Line up designs"),
        TOP("Line up the top edges", "Line up designs"),
        MIDDLE_DOWN("Line up the middles from top to bottom", "Line up designs"),
        BOTTOM("Line up the bottom edges", "Line up designs"),
        SPACE_ACROSS("Space out from left to right", "Space out designs"),
        SPACE_DOWN("Space out from top to bottom", "Space out designs"),
        EARLIER("Sew earlier", "Change order of designs"),
        LATER("Sew later", "Change order of designs"),
        FIRST("Sew first", "Change order of designs"),
        LAST("Sew last", "Change order of designs"),
        PICK_ALL("Pick all designs", "");

        private final String title;
        private final String step;

        Action(String title, String step) {
            this.title = title;
            this.step = step;
        }

        public String title() {
            return title;
        }
    }

    /** One design of the list. The size is empty while it is being measured. */
    public record Row(ObjectId id, int number, String name, String size) {
    }

    /**
     * Everything that is shown.
     *
     * @param open    whether a design or project is open
     * @param rows    the designs in sewing order
     * @param picked  the picked designs
     * @param title   what the numbers are about, empty when nothing is picked
     * @param values  the text of each number field that is shown
     * @param off     why an action can't do anything, for those that can't
     * @param against what lining up lines the designs up with
     * @param scale   what scaling did to the picked designs, or empty
     * @param level   how much that matters
     * @param order   that the designs are sewn in another order than the list, or empty
     * @param saving  that fewer thread changes would save something, or empty
     * @param onTop   that an added design found no free room and lies on another one
     */
    public record Panel(boolean open, List<Row> rows, Set<ObjectId> picked, String title, Map<Measure, String> values,
                        Map<Action, String> off, String against, String scale, Density.Level level, String order,
                        String saving, OnTop onTop) {
    }

    /**
     * A design that found no free room, and the designs that it lies on. Both are empty when there is none to say
     * anything about.
     */
    public record OnTop(String added, List<String> on) {
        private static final OnTop NONE = new OnTop("", List.of());

        /** The line, with each name written as given. Empty when there is nothing to say. */
        public String text(UnaryOperator<String> name) {
            if (on.isEmpty()) {
                return "";
            }
            String under = name.apply(on.getFirst());
            if (on.size() == 2) {
                under += " and " + name.apply(on.get(1));
            } else if (on.size() > 2) {
                under += " and " + (on.size() - 1) + " more";
            }
            return "There was no free room, so " + name.apply(added) + " lies on " + under + ". Move one of them.";
        }
    }

    /**
     * The designs that were added where there was no free room.
     *
     * @param roomless those designs, in sewing order
     * @param involved them and the designs that they were put on
     * @param then     the layout right then
     */
    private record Stacked(List<ObjectId> roomless, Set<ObjectId> involved, Document then) {
    }

    private final DesignViewModel designs;
    private final Outlines outlines;
    private final MachineViewModel machines;
    private final ThreadOrderViewModel threadOrder;
    private final ReadOnlyObjectWrapper<Panel> panel = new ReadOnlyObjectWrapper<>(this, "panel");
    private Reference reference = Reference.CENTER;
    /** The designs of the latest add while their places aren't known yet. */
    private Set<ObjectId> arrived = Set.of();
    private Document arrivedIn;
    private Stacked stacked;

    public ArrangeViewModel(DesignViewModel designs, Outlines outlines, MachineViewModel machines,
                            ThreadOrderViewModel threadOrder) {
        this.designs = designs;
        this.outlines = outlines;
        this.machines = machines;
        this.threadOrder = threadOrder;
        // Also for what the hoop takes out.
        designs.keepPlaces(() -> outlines.arrangement().refit());
        outlines.arrangementProperty().addListener(_ -> update());
        designs.documentProperty().addListener(_ -> update());
        designs.pickedDesignsProperty().addListener(_ -> update());
        designs.designProperty().addListener(_ -> update());
        designs.nameProperty().addListener(_ -> update());
        machines.unitProperty().addListener(_ -> update());
        machines.machineProperty().addListener(_ -> update());
        threadOrder.wouldSaveProperty().addListener(_ -> update());
        threadOrder.reordersDesignsProperty().addListener(_ -> update());
        // Told after the new designs are in the document and picked.
        designs.addedProperty().addListener((_, _, _) -> {
            arrived = designs.pickedDesignsProperty().get();
            arrivedIn = designs.documentProperty().get();
            stacked = null;
            update();
        });
        update();
    }

    public ReadOnlyObjectProperty<Panel> panelProperty() {
        return panel.getReadOnlyProperty();
    }

    public Panel panel() {
        return panel.get();
    }

    public Reference reference() {
        return reference;
    }

    public void setReference(Reference next) {
        reference = next;
        update();
    }

    /** Where an added design goes. */
    public FreePlacement placement() {
        return new FreePlacement(outlines, machines);
    }

    /**
     * Takes what was typed into a number field. A text that is no number changes nothing.
     *
     * @param target the designs that the field showed when it was typed
     */
    public void type(Measure field, String text, Set<ObjectId> target) {
        value(field, text).ifPresent(value -> set(field, value, target));
    }

    /** Takes the typed number, or else the shown one, a small step up or down, or ten steps. */
    public void step(Measure field, String text, int direction, boolean large, Set<ObjectId> target) {
        value(field, text).ifPresent(value -> {
            double step = field == Measure.ANGLE ? STEP_DEGREES
                    : machines.unit() == LengthUnit.INCHES ? STEP_INCHES * 25.4 : STEP_MM;
            set(field, value + direction * step * (large ? LARGE : 1), target);
        });
    }

    private OptionalDouble value(Measure field, String text) {
        return field == Measure.ANGLE ? TypedText.angle(text) : TypedText.length(text, machines.unit());
    }

    private void set(Measure field, double value, Set<ObjectId> target) {
        List<Outlines.Item> items = measured(target);
        boolean size = field == Measure.WIDTH || field == Measure.HEIGHT;
        if (items.isEmpty() || size && !(value > 0)
                || (size || field == Measure.ANGLE) && items.size() != 1) {
            return;
        }
        List<Placed> placed = placed(items);
        Placed first = placed.getFirst();
        List<Transform> next = switch (field) {
            case ACROSS -> TypedValues.x(placed, reference, value);
            case DOWN -> TypedValues.y(placed, reference, value);
            case WIDTH -> List.of(TypedValues.width(first, reference, value));
            case HEIGHT -> List.of(TypedValues.height(first, reference, value));
            case ANGLE -> List.of(TypedValues.degrees(first, value));
        };
        apply(switch (field) {
            case ACROSS, DOWN -> "Move design";
            case WIDTH, HEIGHT -> "Resize design";
            case ANGLE -> "Turn design";
        }, items, next);
    }

    /** Does what a button or menu entry says, when it can. */
    public void run(Action action) {
        if (panel().off().containsKey(action)) {
            return;
        }
        Set<ObjectId> picked = designs.pickedDesignsProperty().get();
        switch (action) {
            case PICK_ALL -> designs.pickDesigns(ids());
            case TAKE_OUT -> designs.takeOut(picked);
            case DUPLICATE -> duplicate(picked);
            case EARLIER, LATER, FIRST, LAST -> designs.reorder(reordered(action, picked));
            default -> {
                List<Outlines.Item> items = measured(picked);
                if (!items.isEmpty()) {
                    apply(action.step, items, arranged(action, placed(items)));
                }
            }
        }
    }

    /** Takes these designs out, whether they are picked or not. */
    public void takeOut(Set<ObjectId> which) {
        designs.takeOut(which);
    }

    /** Sews the picked designs, or the one that was dragged, before the design at this place of the list. */
    public void moveTo(Set<ObjectId> moved, int before) {
        List<ObjectId> all = ids();
        List<ObjectId> order = new ArrayList<>(all.stream().filter(id -> !moved.contains(id)).toList());
        int place = (int) all.stream().limit(before).filter(id -> !moved.contains(id)).count();
        order.addAll(place, all.stream().filter(moved::contains).toList());
        designs.reorder(order);
    }

    private List<ObjectId> ids() {
        return designs.documentProperty().get().objects().stream().map(DesignObject::id).toList();
    }

    private List<ObjectId> reordered(Action action, Set<ObjectId> picked) {
        List<ObjectId> order = new ArrayList<>(ids());
        List<ObjectId> moved = order.stream().filter(picked::contains).toList();
        List<ObjectId> others = order.stream().filter(id -> !picked.contains(id)).toList();
        switch (action) {
            case FIRST -> {
                order = new ArrayList<>(moved);
                order.addAll(others);
            }
            case LAST -> {
                order = new ArrayList<>(others);
                order.addAll(moved);
            }
            default -> {
                int step = action == Action.EARLIER ? -1 : 1;
                int from = action == Action.EARLIER ? 1 : order.size() - 2;
                for (int i = from; i >= 0 && i < order.size(); i -= step) {
                    if (picked.contains(order.get(i)) && !picked.contains(order.get(i + step))) {
                        ObjectId other = order.set(i + step, order.get(i));
                        order.set(i, other);
                    }
                }
            }
        }
        return order;
    }

    /** Each copy goes where there is room. The copies are made in sewing order. */
    private void duplicate(Set<ObjectId> picked) {
        Outlines.Arrangement arrangement = outlines.arrangement();
        // A design that sews nothing has no shape, and its copy stays with it.
        Iterator<Optional<Placed>> next = ids().stream().filter(picked::contains).map(arrangement::of).iterator();
        List<Placed> others = new ArrayList<>(arrangement.items().stream().map(Outlines.Item::placed).toList());
        Field field = field();
        UnaryOperator<Transform> place = transform -> next.next()
                .map(design -> {
                    Placed copy = design.with(transform);
                    Placed placed = copy.with(FreePlace.of(copy, others, field));
                    others.add(placed);
                    return placed.transform();
                })
                .orElse(transform);
        designs.copy(picked, place);
    }

    private List<Transform> arranged(Action action, List<Placed> placed) {
        Field field = field();
        return switch (action) {
            case TURN -> each(placed, transform -> transform.turnedBy(90));
            case MIRROR_ACROSS -> each(placed, Transform::mirroredLeftToRight);
            case MIRROR_DOWN -> each(placed, Transform::mirroredTopToBottom);
            case CENTER -> Align.center(placed, field);
            case FIT -> FitToHoop.fit(placed, field).transforms();
            case LEFT -> lineUp(placed, Alignment.LEFT);
            case MIDDLE_ACROSS -> lineUp(placed, Alignment.CENTER);
            case RIGHT -> lineUp(placed, Alignment.RIGHT);
            case TOP -> lineUp(placed, Alignment.TOP);
            case MIDDLE_DOWN -> lineUp(placed, Alignment.MIDDLE);
            case BOTTOM -> lineUp(placed, Alignment.BOTTOM);
            case SPACE_ACROSS -> Align.distribute(placed, Axis.X);
            case SPACE_DOWN -> Align.distribute(placed, Axis.Y);
            default -> throw new IllegalArgumentException(action + " moves nothing");
        };
    }

    private List<Transform> lineUp(List<Placed> placed, Alignment alignment) {
        return placed.size() == 1 ? Align.toField(placed, alignment, field())
                : Align.toEachOther(placed, alignment);
    }

    private static List<Transform> each(List<Placed> placed, Function<Transform, Transform> change) {
        return placed.stream().map(design -> change.apply(design.transform())).toList();
    }

    private Field field() {
        return Field.of(machines.machine());
    }

    private static List<Placed> placed(List<Outlines.Item> items) {
        return items.stream().map(Outlines.Item::placed).toList();
    }

    private void apply(String step, List<Outlines.Item> items, List<Transform> next) {
        Map<ObjectId, Transform> changes = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            if (!items.get(i).placed().transform().equals(next.get(i))) {
                changes.put(items.get(i).id(), next.get(i));
            }
        }
        if (!changes.isEmpty()) {
            designs.transform(step, outlines.arrangement().keeping(changes));
        }
    }

    /** The designs among these that can be arranged now, none while one of them isn't measured. */
    private List<Outlines.Item> measured(Set<ObjectId> which) {
        Outlines.Arrangement arrangement = outlines.arrangement();
        return arrangement.ready(which) ? arrangement.among(which) : List.of();
    }

    private void update() {
        Document document = designs.documentProperty().get();
        Set<ObjectId> picked = designs.pickedDesignsProperty().get();
        LengthUnit unit = machines.unit();
        List<Row> rows = new ArrayList<>();
        for (DesignObject object : document.objects()) {
            List<Outlines.Item> own = outlines.arrangement().among(List.of(object.id()));
            String size = "";
            if (!own.isEmpty()) {
                Bounds written = outlines.arrangement().written(own);
                size = unit.format(written.width(), written.height());
            }
            rows.add(new Row(object.id(), rows.size() + 1, designs.nameOf(object.id()), size));
        }
        List<Outlines.Item> items = picked.isEmpty() ? List.of() : measured(picked);
        Map<Measure, String> values = new EnumMap<>(Measure.class);
        if (!items.isEmpty()) {
            Values now = Values.of(placed(items), reference);
            Bounds written = outlines.arrangement().written(items);
            values.put(Measure.ACROSS, TypedText.length(now.xMm(), unit));
            values.put(Measure.DOWN, TypedText.length(now.yMm(), unit));
            if (picked.size() == 1) {
                values.put(Measure.WIDTH, TypedText.length(written.width(), unit));
                values.put(Measure.HEIGHT, TypedText.length(written.height(), unit));
                values.put(Measure.ANGLE, TypedText.degrees(now.degrees()));
            }
        }
        String title = picked.isEmpty() ? ""
                : picked.size() == 1 ? designs.nameOf(picked.iterator().next()) : picked.size() + " designs";
        double worst = worstScale(document, picked);
        String scale = ScaleText.of(worst);
        if (!scale.isEmpty()) {
            scale = picked.size() == 1 ? Character.toUpperCase(scale.charAt(0)) + scale.substring(1)
                    : "Most changed: " + scale;
        }
        String order = threadOrder.reordersDesignsProperty().get()
                ? "\"Fewer thread changes\" sews the designs in another order than this list." : "";
        int saved = document.objects().size() > 1 ? threadOrder.wouldSaveProperty().get() : 0;
        String saving = saved == 0 ? "" : "Sewing in another order would save " + saved
                + (saved == 1 ? " thread change." : " thread changes.");
        panel.set(new Panel(designs.design().isPresent(), List.copyOf(rows), picked, title, values,
                off(document, picked, items),
                picked.size() == 1 ? "Line up in the sewing field" : "Line up with each other", scale,
                ScaleText.level(worst), order, saving, onTop(document)));
    }

    /**
     * The line about designs that were added on top of others. A design that finds room is added beside those before
     * it, so one that overlaps an earlier one right after it was added found none. The line stays while only these
     * designs and the ones below them are changed and one of those that found no room still lies on another design.
     * It goes for good with anything else.
     */
    private OnTop onTop(Document document) {
        if (!arrived.isEmpty()) {
            if (!document.equals(arrivedIn)) {
                arrived = Set.of();
            } else if (outlines.arrangement().waiting().isEmpty()) {
                stacked = stacked(document, arrived);
                arrived = Set.of();
            }
        }
        if (stacked == null) {
            return OnTop.NONE;
        }
        if (!onlyMoved(stacked, document)) {
            stacked = null;
            return OnTop.NONE;
        }
        if (!outlines.arrangement().waiting().isEmpty()) {
            return OnTop.NONE;
        }
        // Said of a design that lies on an earlier one, and otherwise of one that only a later one lies on now.
        for (boolean earlier : new boolean[] {true, false}) {
            for (ObjectId design : stacked.roomless()) {
                List<ObjectId> on = lyingUnder(document, design, earlier);
                if (!on.isEmpty()) {
                    return new OnTop(designs.nameOf(design), on.stream().map(designs::nameOf).toList());
                }
            }
        }
        stacked = null;
        return OnTop.NONE;
    }

    private static boolean onlyMoved(Stacked stacked, Document document) {
        Map<ObjectId, Transform> now = new LinkedHashMap<>();
        for (ObjectId id : stacked.involved()) {
            Optional<DesignObject> object = document.object(id);
            if (object.isEmpty()) {
                return false;
            }
            now.put(id, object.get().transform());
        }
        return stacked.then().withTransforms(now).equals(document);
    }

    private Stacked stacked(Document document, Set<ObjectId> added) {
        List<ObjectId> roomless = new ArrayList<>();
        Set<ObjectId> involved = new LinkedHashSet<>();
        for (DesignObject object : document.objects()) {
            List<ObjectId> on = added.contains(object.id())
                    ? lyingUnder(document, object.id(), true)
                    : List.of();
            if (!on.isEmpty()) {
                roomless.add(object.id());
                involved.add(object.id());
                involved.addAll(on);
            }
        }
        return roomless.isEmpty() ? null : new Stacked(roomless, involved, document);
    }

    /** The designs that overlap this one, either only those that are sewn before it or all. */
    private List<ObjectId> lyingUnder(Document document, ObjectId design, boolean earlier) {
        List<ObjectId> found = new ArrayList<>();
        for (DesignObject other : document.objects()) {
            if (other.id().equals(design)) {
                if (earlier) {
                    break;
                }
            } else if (overlap(design, other.id())) {
                found.add(other.id());
            }
        }
        return found;
    }

    /** Whether the areas that two designs reach cover each other, which is what a free place rules out. */
    private boolean overlap(ObjectId one, ObjectId other) {
        Optional<Bounds> a = outlines.arrangement().of(one).map(placed -> placed.outline().reach(placed.transform()));
        Optional<Bounds> b = outlines.arrangement().of(other)
                .map(placed -> placed.outline().reach(placed.transform()));
        return a.isPresent() && b.isPresent() && a.get().minX() < b.get().maxX() && b.get().minX() < a.get().maxX()
                && a.get().minY() < b.get().maxY() && b.get().minY() < a.get().maxY();
    }

    /** The scale that matters most among these designs: of the worst level, the largest change. */
    private static double worstScale(Document document, Set<ObjectId> picked) {
        return document.objects().stream()
                .filter(object -> picked.contains(object.id()))
                .map(object -> object.transform().scale())
                .max(Comparator.<Double, Density.Level>comparing(ScaleText::level)
                        .thenComparingDouble(scale -> Math.abs(Math.log(scale))))
                .orElse(1.0);
    }

    private Map<Action, String> off(Document document, Set<ObjectId> picked, List<Outlines.Item> items) {
        Map<Action, String> off = new EnumMap<>(Action.class);
        int count = document.objects().size();
        if (count == 0 || picked.size() == count) {
            off.put(Action.PICK_ALL, count == 0 ? "There is no design." : "All designs are picked.");
        }
        if (picked.isEmpty()) {
            for (Action action : Action.values()) {
                if (action != Action.PICK_ALL) {
                    off.put(action, PICK);
                }
            }
            return off;
        }
        order(document, picked, off);
        String unmeasured = null;
        if (items.isEmpty()) {
            unmeasured = outlines.arrangement().ready(picked) ? "The design has no stitches."
                    : MEASURING;
        }
        for (Action action : Action.values()) {
            boolean geometry = switch (action) {
                case DUPLICATE, TAKE_OUT, EARLIER, LATER, FIRST, LAST, PICK_ALL -> false;
                default -> true;
            };
            if (geometry) {
                String why = unmeasured != null ? unmeasured : why(action, placed(items));
                if (why != null) {
                    off.put(action, why);
                }
            }
        }
        // A copy goes where there is room, which only the shapes of all designs can tell.
        if (!outlines.arrangement().waiting().isEmpty()) {
            off.put(Action.DUPLICATE, MEASURING);
        }
        if (count + picked.size() > Document.MOST_OBJECTS) {
            off.put(Action.DUPLICATE, "A layout holds at most " + Document.MOST_OBJECTS + " designs.");
        }
        return off;
    }

    private void order(Document document, Set<ObjectId> picked, Map<Action, String> off) {
        List<ObjectId> all = document.objects().stream().map(DesignObject::id).toList();
        for (Action action : List.of(Action.EARLIER, Action.LATER, Action.FIRST, Action.LAST)) {
            if (reordered(action, picked).equals(all)) {
                boolean start = action == Action.EARLIER || action == Action.FIRST;
                off.put(action, all.size() < 2 ? "There is only one design."
                        : start ? "It is sewn first already." : "It is sewn last already.");
            }
        }
    }

    /** Why this would move nothing, or null when it would do something. */
    private String why(Action action, List<Placed> placed) {
        if (action == Action.SPACE_ACROSS || action == Action.SPACE_DOWN) {
            if (placed.size() < 3) {
                return "Pick at least three designs.";
            }
            boolean across = action == Action.SPACE_ACROSS;
            if (!Align.canDistribute(placed, across ? Axis.X : Axis.Y)) {
                return "They are too " + (across ? "wide" : "high") + " to lie side by side.";
            }
        }
        if (action == Action.FIT && !FitToHoop.fit(placed, field()).fits()) {
            return "It can't be made small or large enough to fit the hoop.";
        }
        if (action == Action.TURN || action == Action.MIRROR_ACROSS || action == Action.MIRROR_DOWN) {
            return null;
        }
        List<Transform> next = arranged(action, placed);
        for (int i = 0; i < placed.size(); i++) {
            if (!same(placed.get(i), next.get(i))) {
                return null;
            }
        }
        return switch (action) {
            case CENTER -> "It is in the middle already.";
            case FIT -> "It fits the hoop already.";
            case SPACE_ACROSS, SPACE_DOWN -> "They are spaced evenly already.";
            default -> "It is lined up already.";
        };
    }

    private static boolean same(Placed design, Transform next) {
        Bounds now = design.bounds();
        Bounds then = design.with(next).bounds();
        return Math.abs(now.minX() - then.minX()) < SAME_MM && Math.abs(now.minY() - then.minY()) < SAME_MM
                && Math.abs(now.maxX() - then.maxX()) < SAME_MM && Math.abs(now.maxY() - then.maxY()) < SAME_MM;
    }
}
