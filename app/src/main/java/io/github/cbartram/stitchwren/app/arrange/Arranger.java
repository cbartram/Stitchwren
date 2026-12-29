// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Axis;
import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.engine.arrange.Guide;
import io.github.cbartram.stitchwren.engine.arrange.Handle;
import io.github.cbartram.stitchwren.engine.arrange.Handles;
import io.github.cbartram.stitchwren.engine.arrange.Moves;
import io.github.cbartram.stitchwren.engine.arrange.Placed;
import io.github.cbartram.stitchwren.engine.document.Document;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.scene.input.KeyCode;

/**
 * What the mouse and the keys do with the designs in the hoop. A drag, and arrow keys that are held down, change
 * nothing in the document until they end, which {@link #live()} shows meanwhile. They end as one step of the history.
 * Places on the screen are pixels from the middle of the canvas.
 */
public final class Arranger {
    /** How far the mouse goes before it is a drag. */
    static final double DRAG_PIXELS = 4;
    static final double SNAP_PIXELS = 8;
    /** How far beside a design a click still takes it. */
    private static final double PICK_PIXELS = 4;

    /** @param shortcut Ctrl, or Command on a Mac */
    public record Modifiers(boolean shift, boolean shortcut, boolean alt) {
        public static final Modifiers NONE = new Modifiers(false, false, false);
    }

    /** Which button of the mouse is down. */
    public enum Button {
        PRIMARY,
        MIDDLE
    }

    public enum Kind {
        MOVE,
        RESIZE,
        TURN
    }

    /** How far the view has to move. */
    public record Pan(double dx, double dy) {
    }

    /**
     * A change that the hoop shows and the document doesn't have yet.
     *
     * @param ids        the designs that change
     * @param transforms where they are now
     * @param motion     how a picture of them as they were has to move
     * @param guides     the lines that they are snapped to
     * @param outside    those of them that are outside of the sewing field
     * @param document   the document as it was when the change began
     * @param keys       whether arrow keys make it, and not the mouse
     */
    public record Live(Kind kind, Set<ObjectId> ids, Map<ObjectId, Transform> transforms, Motion motion,
                       List<Guide> guides, List<ObjectId> outside, Document document, boolean keys) {
    }

    /** A picked design and its frame. */
    public record Framed(ObjectId id, FrameBox box, boolean outside) {
    }

    private record Press(double x, double y, Point at, Button button, boolean space, Handle handle, boolean body,
                         FrameBox box) {
    }

    private final DesignViewModel designs;
    private final Outlines outlines;
    private final MachineViewModel machines;
    private Runnable onChange = () -> { };
    private Press press;
    private boolean dragging;
    private double lastX;
    private double lastY;
    /** The designs as they were when the change began. */
    private List<Outlines.Item> start = List.of();
    private List<Placed> others = List.of();
    private Outlines.Arrangement arrangement = Outlines.Arrangement.EMPTY;
    private Live live;
    private double nudgeX;
    private double nudgeY;
    /** Where the last click was, or null. */
    private Point clicked;

    public Arranger(DesignViewModel designs, Outlines outlines, MachineViewModel machines) {
        this.designs = designs;
        this.outlines = outlines;
        this.machines = machines;
        // A change from elsewhere, such as designs that were added meanwhile, wins over one that isn't there yet. So
        // does another pick: what began on a design ends there, and never goes on with another one.
        designs.documentProperty().addListener((_, _, _) -> endHeld());
        designs.pickedDesignsProperty().addListener((_, _, _) -> endHeld());
    }

    private void endHeld() {
        if (holdsDesigns() || live != null && designs.documentProperty().get() != live.document()) {
            cancel();
        }
    }

    /** Runs when {@link #live()} changes. */
    public void onChange(Runnable action) {
        onChange = action;
    }

    public Optional<Live> live() {
        return Optional.ofNullable(live);
    }

    /** Whether the mouse is down to change designs or has started to. */
    public boolean holdsDesigns() {
        return press != null && !press.space() && press.button() == Button.PRIMARY
                && (press.handle() != null || press.body());
    }

    public Field field() {
        return Field.of(machines.machine());
    }

    /** The picked designs with their frames, as the hoop shows them now. */
    public List<Framed> frames(HoopView view) {
        Field field = field();
        List<Framed> frames = new ArrayList<>();
        for (Outlines.Item item : outlines.arrangement().among(designs.pickedDesignsProperty().get())) {
            Placed placed = item.placed();
            if (live != null && live.transforms().containsKey(item.id())) {
                placed = placed.with(live.transforms().get(item.id()));
            }
            frames.add(new Framed(item.id(), FrameBox.of(placed, view.scale()), !placed.inside(field)));
        }
        return frames;
    }

    /** Whether the frames have handles, which only one design has. */
    public boolean hasHandles() {
        Set<ObjectId> picked = designs.pickedDesignsProperty().get();
        return picked.size() == 1 && outlines.arrangement().among(picked).size() == 1;
    }

    public void press(double x, double y, HoopView view, Button button, boolean space) {
        cancel();
        Point at = view.at(x, y);
        Handle handle = null;
        boolean body = false;
        FrameBox box = null;
        if (button == Button.PRIMARY && !space) {
            List<Framed> frames = frames(view);
            if (hasHandles()) {
                box = frames.getFirst().box();
                handle = box.handleAt(at).orElse(null);
            }
            body = handle == null && frames.stream().anyMatch(frame -> frame.box().contains(at));
        }
        press = new Press(x, y, at, button, space, handle, body, box);
        dragging = false;
        lastX = x;
        lastY = y;
    }

    /** @return how far the view has to move, when this drag moves it */
    public Optional<Pan> drag(double x, double y, HoopView view, Modifiers modifiers) {
        if (press == null) {
            return Optional.empty();
        }
        if (!dragging) {
            if (Math.hypot(x - press.x(), y - press.y()) <= DRAG_PIXELS) {
                return Optional.empty();
            }
            dragging = true;
            if (press.handle() != null || press.body()) {
                begin(press.handle() == null ? Kind.MOVE : press.handle() == Handle.TURN ? Kind.TURN : Kind.RESIZE,
                        false);
            }
        }
        if (press.handle() == null && !press.body()) {
            Pan pan = new Pan(x - lastX, y - lastY);
            lastX = x;
            lastY = y;
            return Optional.of(pan);
        }
        lastX = x;
        lastY = y;
        move(view.at(x, y), view, modifiers);
        return Optional.empty();
    }

    /** The keys that change a drag were pressed or let go while the mouse stands still. */
    public void modifiers(HoopView view, Modifiers modifiers) {
        if (dragging && live != null && !live.keys()) {
            move(view.at(lastX, lastY), view, modifiers);
        }
    }

    /** Ends a drag, or takes a click. */
    public void release(double x, double y, HoopView view, Modifiers modifiers) {
        Press was = press;
        press = null;
        if (was == null) {
            return;
        }
        if (dragging) {
            dragging = false;
            commit();
            return;
        }
        // A touch screen scrolls without drags, so a finger that comes up far away wasn't a click either.
        if (was.space() || was.button() != Button.PRIMARY || was.handle() != null
                || Math.hypot(x - was.x(), y - was.y()) > DRAG_PIXELS) {
            return;
        }
        boolean samePlace = clicked != null && Math.hypot(x - clicked.x(), y - clicked.y()) <= DRAG_PIXELS;
        clicked = new Point(x, y);
        List<ObjectId> under = Picking.under(outlines.arrangement().items(), designs.documentProperty().get(),
                was.at(), PICK_PIXELS / view.scale());
        // A frame that is larger than its design is also the design.
        if (under.isEmpty()) {
            under = frames(view).stream().filter(frame -> frame.box().contains(was.at())).map(Framed::id).toList();
        }
        designs.pickDesigns(Picking.click(under, designs.pickedDesignsProperty().get(),
                modifiers.shift() || modifiers.shortcut(), samePlace));
    }

    public HoopCursor cursor(double x, double y, HoopView view, boolean space) {
        if (dragging && press != null) {
            if (press.handle() != null) {
                return HoopCursor.of(press.handle(), press.box().degrees());
            }
            return press.body() ? HoopCursor.MOVE : HoopCursor.PANNING;
        }
        if (space) {
            return HoopCursor.PAN_READY;
        }
        Point at = view.at(x, y);
        List<Framed> frames = frames(view);
        if (hasHandles()) {
            FrameBox box = frames.getFirst().box();
            Optional<Handle> handle = box.handleAt(at);
            if (handle.isPresent()) {
                return HoopCursor.of(handle.get(), box.degrees());
            }
        }
        return frames.stream().anyMatch(frame -> frame.box().contains(at)) ? HoopCursor.MOVE : HoopCursor.DEFAULT;
    }

    /**
     * What a key does with the designs. Arrows move the picked ones by 1 mm, with Shift by 10 mm and with Alt by
     * 0.1 mm. N and Page Down go to the next design in sewing order, with Shift and with Page Up to the one before.
     * Delete takes the picked designs out, and Escape lets them go. While the mouse holds a design, no key does any of
     * this, and Escape lets go of the mouse instead.
     *
     * @return false when the key isn't for the designs
     */
    public boolean key(KeyCode key, Modifiers modifiers) {
        if (holdsDesigns()) {
            if (key == KeyCode.ESCAPE) {
                cancel();
            }
            return true;
        }
        if (modifiers.shortcut()) {
            return false;
        }
        Set<ObjectId> picked = designs.pickedDesignsProperty().get();
        if (key.isArrowKey()) {
            if (picked.isEmpty()) {
                return false;
            }
            double step = modifiers.alt() ? 0.1 : modifiers.shift() ? 10 : 1;
            boolean across = key == KeyCode.LEFT || key == KeyCode.RIGHT || key == KeyCode.KP_LEFT
                    || key == KeyCode.KP_RIGHT;
            double way = key == KeyCode.LEFT || key == KeyCode.KP_LEFT || key == KeyCode.UP || key == KeyCode.KP_UP
                    ? -step : step;
            nudge(across ? way : 0, across ? 0 : way);
            return true;
        }
        if (modifiers.alt()) {
            return false;
        }
        boolean next = key == KeyCode.N && !modifiers.shift() || key == KeyCode.PAGE_DOWN;
        if (next || key == KeyCode.N || key == KeyCode.PAGE_UP) {
            return step(next ? 1 : -1);
        }
        if (picked.isEmpty()) {
            return false;
        }
        if (key == KeyCode.DELETE || key == KeyCode.BACK_SPACE) {
            designs.takeOut(picked);
            return true;
        }
        if (key == KeyCode.ESCAPE) {
            designs.pickDesigns(List.of());
            return true;
        }
        return false;
    }

    /** Puts what {@link #live()} shows into the document, as one step. */
    public void commit() {
        Live done = live;
        if (done == null) {
            return;
        }
        Outlines.Arrangement was = arrangement;
        live = null;
        dragging = false;
        // A drag that ends where it began is no change.
        if (start.stream().anyMatch(item -> !item.placed().transform().equals(done.transforms().get(item.id())))) {
            DesignViewModel.Gesture gesture = designs.beginGesture(name(done.kind(), done.ids().size()));
            gesture.transform(was.keeping(done.transforms()));
            gesture.end();
        }
        onChange.run();
    }

    /** Lets go of a drag or of held arrows, so that nothing has changed. */
    public void cancel() {
        boolean had = live != null;
        press = null;
        dragging = false;
        live = null;
        if (had) {
            onChange.run();
        }
    }

    private static String name(Kind kind, int count) {
        String what = count == 1 ? " design" : " designs";
        return switch (kind) {
            case MOVE -> "Move" + what;
            case RESIZE -> "Resize" + what;
            case TURN -> "Turn" + what;
        };
    }

    private boolean begin(Kind kind, boolean keys) {
        arrangement = outlines.arrangement();
        Set<ObjectId> picked = designs.pickedDesignsProperty().get();
        start = arrangement.among(picked);
        if (start.isEmpty()) {
            return false;
        }
        others = arrangement.without(picked).stream().map(Outlines.Item::placed).toList();
        Map<ObjectId, Transform> same = new LinkedHashMap<>();
        start.forEach(item -> same.put(item.id(), item.placed().transform()));
        live = new Live(kind, Set.copyOf(same.keySet()), same, Motion.NONE, List.of(), outside(same),
                designs.documentProperty().get(), keys);
        onChange.run();
        return true;
    }

    private void move(Point to, HoopView view, Modifiers modifiers) {
        if (live == null) {
            return;
        }
        List<Placed> selection = start.stream().map(Outlines.Item::placed).toList();
        List<Transform> next;
        List<Guide> guides = List.of();
        if (live.kind() == Kind.MOVE) {
            double dx = to.x() - press.at().x();
            double dy = to.y() - press.at().y();
            // Shift keeps the move straight, along the longer way.
            boolean level = modifiers.shift() && Math.abs(dx) >= Math.abs(dy);
            boolean upright = modifiers.shift() && !level;
            double reach = modifiers.shortcut() ? 0 : SNAP_PIXELS / view.scale();
            Moves.Snapped snapped = Moves.snapped(selection, upright ? 0 : dx, level ? 0 : dy, others, field(), reach);
            next = snapped.transforms();
            guides = snapped.guides();
            if (modifiers.shift()) {
                next = Moves.by(selection, upright ? 0 : snapped.dxMm(), level ? 0 : snapped.dyMm());
                guides = guides.stream()
                        .filter(guide -> guide.axis() == (level ? Axis.X
                                : Axis.Y))
                        .toList();
            }
        } else if (live.kind() == Kind.TURN) {
            next = List.of(Handles.drag(selection.getFirst(), Handle.TURN, press.at(), to, false, modifiers.shift()));
        } else {
            Point way = press.box().onDesign(to.x() - press.at().x(), to.y() - press.at().y());
            next = List.of(Handles.drag(selection.getFirst(), press.handle(), press.at(),
                    new Point(press.at().x() + way.x(), press.at().y() + way.y()), modifiers.alt(), false));
        }
        show(next, guides);
    }

    private void nudge(double dx, double dy) {
        if (press != null) {
            return;
        }
        if (live == null) {
            nudgeX = 0;
            nudgeY = 0;
            if (!begin(Kind.MOVE, true)) {
                return;
            }
        }
        nudgeX += dx;
        nudgeY += dy;
        show(Moves.by(start.stream().map(Outlines.Item::placed).toList(), nudgeX, nudgeY), List.of());
    }

    private void show(List<Transform> next, List<Guide> guides) {
        Map<ObjectId, Transform> transforms = new LinkedHashMap<>();
        for (int i = 0; i < start.size(); i++) {
            transforms.put(start.get(i).id(), next.get(i));
        }
        live = new Live(live.kind(), live.ids(), transforms,
                Motion.between(start.getFirst().placed(), next.getFirst()), guides, outside(transforms),
                live.document(), live.keys());
        onChange.run();
    }

    private List<ObjectId> outside(Map<ObjectId, Transform> transforms) {
        Field field = field();
        return start.stream()
                .filter(item -> !item.placed().with(transforms.get(item.id())).inside(field))
                .map(Outlines.Item::id)
                .toList();
    }

    private boolean step(int by) {
        List<Outlines.Item> items = outlines.arrangement().items();
        if (items.isEmpty()) {
            return false;
        }
        Set<ObjectId> picked = new LinkedHashSet<>(designs.pickedDesignsProperty().get());
        int at = -1;
        for (int i = 0; i < items.size(); i++) {
            if (picked.contains(items.get(i).id()) && (by > 0 || at < 0)) {
                at = i;
            }
        }
        int next = at < 0 ? by > 0 ? 0 : items.size() - 1 : Math.floorMod(at + by, items.size());
        designs.pickDesigns(List.of(items.get(next).id()));
        return true;
    }
}
