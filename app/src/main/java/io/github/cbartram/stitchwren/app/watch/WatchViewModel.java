// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.Arrays;
import java.util.Locale;
import javafx.beans.InvalidationListener;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.input.KeyCode;

/**
 * How far the design is sewn in what the window shows. The position is a number of stitches from 0 to all. It stands at
 * all of them when a design opens and after every change, and then nothing is being watched.
 *
 * <p>It only changes what is shown. Saving, sending, printing, the checks and the facts take the plan as it is.
 */
public final class WatchViewModel {
    public enum Direction {
        STOPPED,
        FORWARD,
        BACKWARD
    }

    private static final int MANY = 100;

    private final ObservableValue<StitchPlan> plan;
    private final ReadOnlyIntegerWrapper position = new ReadOnlyIntegerWrapper(this, "position");
    private final ReadOnlyIntegerWrapper resting = new ReadOnlyIntegerWrapper(this, "resting");
    private final ReadOnlyIntegerWrapper shown = new ReadOnlyIntegerWrapper(this, "shown");
    private final ReadOnlyStringWrapper said = new ReadOnlyStringWrapper(this, "said", "");
    private final ReadOnlyObjectWrapper<Direction> direction =
            new ReadOnlyObjectWrapper<>(this, "direction", Direction.STOPPED);
    private final ObjectProperty<Speed> speed = new SimpleObjectProperty<>(this, "speed", Speed.FAST);
    private final BooleanProperty stopAtChanges = new SimpleBooleanProperty(this, "stopAtChanges", true);
    private StitchPlan counted;
    private int count;
    private int[] counts = new int[0];
    private StitchPlan ordered;
    private SewOrder order;
    private int[] changes = new int[0];
    private Playback playback;

    /** @param document anything that changes with every change of the layout */
    public WatchViewModel(ObservableValue<StitchPlan> plan, ObservableValue<?> document) {
        this.plan = plan;
        plan.addListener((InvalidationListener) _ -> showAll());
        document.addListener((InvalidationListener) _ -> {
            document.getValue();
            showAll();
        });
        showAll();
    }

    /** The plan as it is sewn, or null without a design. */
    public SewOrder order() {
        StitchPlan now = plan.getValue();
        if (now != ordered) {
            ordered = now;
            order = now == null ? null : new SewOrder(now);
            changes = now == null ? new int[0] : order.changes();
        }
        return order;
    }

    /** How many stitches each part has. Counted once for a plan, and not to be changed. */
    public int[] counts() {
        stitches();
        return counts;
    }

    public int stitches() {
        StitchPlan now = plan.getValue();
        if (now != counted) {
            counted = now;
            counts = now == null ? new int[0] : now.blocks().stream().mapToInt(StitchBlock::stitchCount).toArray();
            count = Arrays.stream(counts).sum();
        }
        return count;
    }

    public ReadOnlyIntegerProperty positionProperty() {
        return position.getReadOnlyProperty();
    }

    public int position() {
        return position.get();
    }

    /** The position when it last stopped or was stepped, which is what a screen reader hears. */
    public ReadOnlyIntegerProperty restingProperty() {
        return resting.getReadOnlyProperty();
    }

    /**
     * How many stitches the picture on the hoop holds, which the words beside it say. It follows the position when the
     * picture for it is there, and is all of them at once when nothing is watched.
     */
    public ReadOnlyIntegerProperty shownProperty() {
        return shown.getReadOnlyProperty();
    }

    public int shown() {
        return shown.get();
    }

    /** Called by what draws, when the picture with this many stitches is on screen. */
    public void showed(int stitches) {
        if (watching()) {
            shown.set(Math.clamp(stitches, 0, stitches()));
        }
    }

    /** The thread that the last change on the way asked for, while playing. What a screen reader hears then. */
    public ReadOnlyStringProperty saidProperty() {
        return said.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<Direction> directionProperty() {
        return direction.getReadOnlyProperty();
    }

    public Direction direction() {
        return direction.get();
    }

    public ObjectProperty<Speed> speedProperty() {
        return speed;
    }

    public BooleanProperty stopAtChangesProperty() {
        return stopAtChanges;
    }

    /** Whether only a part of the design is shown. */
    public boolean watching() {
        return position.get() < stitches();
    }

    /** Goes to a place and stops playing. */
    public void moveTo(int stitch) {
        stop();
        set(stitch);
        resting.set(position.get());
    }

    /**
     * Goes to where this part, counted from 0, starts. Playing forward goes on from there, and playing backward stops,
     * because it would leave the part at once.
     */
    public void toPart(int part) {
        boolean forward = direction.get() == Direction.FORWARD;
        moveTo(Arrays.stream(counts()).limit(part).sum());
        // After the last stitch there is nothing to play, and playing from there would start over.
        if (forward && position.get() < stitches()) {
            toggle(Direction.FORWARD);
        }
    }

    /** Moves along while the handle is dragged, which a screen reader hears at its end, see {@link #rest}. */
    public void dragTo(int stitch) {
        stop();
        set(stitch);
    }

    private void set(int stitch) {
        position.set(Math.clamp(stitch, 0, stitches()));
        if (!watching()) {
            shown.set(position.get());
        }
    }

    public void rest() {
        resting.set(position.get());
    }

    public void showAll() {
        direction.set(Direction.STOPPED);
        playback = null;
        said.set("");
        set(stitches());
        resting.set(position.get());
    }

    public void stop() {
        if (playback != null) {
            playback = null;
            direction.set(Direction.STOPPED);
            resting.set(position.get());
        }
    }

    /** Starts playing this way, or stops when it already does. From the far end it starts over. */
    public void toggle(Direction way) {
        boolean stop = way == Direction.STOPPED || direction.get() == way;
        stop();
        if (stop || stitches() == 0) {
            return;
        }
        boolean forward = way == Direction.FORWARD;
        if (position.get() == (forward ? stitches() : 0)) {
            set(forward ? 0 : stitches());
        }
        said.set("");
        playback = new Playback(forward, position.get());
        direction.set(way);
    }

    /** Play or pause, forward. */
    public void playOrPause() {
        toggle(direction.get() == Direction.STOPPED ? Direction.FORWARD : direction.get());
    }

    /** Moves on by the time that passed, while playing. */
    public void tick(double seconds) {
        if (playback == null) {
            return;
        }
        int all = stitches();
        SewOrder sews = order();
        int from = position.get();
        set(playback.advance(seconds, speed.get().rate(all), stopAtChanges.get() ? changes : new int[0], all));
        sews.changedBetween(from, position.get()).ifPresent(thread ->
                said.set("Next thread: " + DesignFactsViewModel.threadName(thread)));
        if (position.get() == (playback.forward() ? all : 0)) {
            stop();
        }
    }

    /** What a key does on the handle of the timeline, and whether it does anything. */
    public boolean onKey(KeyCode key, boolean shift) {
        if (stitches() == 0) {
            return false;
        }
        int step = shift ? MANY : 1;
        switch (key) {
            case LEFT, DOWN -> moveTo(position.get() - step);
            case RIGHT, UP -> moveTo(position.get() + step);
            case PAGE_UP -> moveTo(order().previousPart(position.get()));
            case PAGE_DOWN -> moveTo(order().nextPart(position.get()));
            case HOME -> moveTo(0);
            case END -> moveTo(stitches());
            case SPACE -> playOrPause();
            default -> {
                return false;
            }
        }
        return true;
    }

    /** What the hoop says while only a part is shown. */
    public String shows() {
        return "Shows " + number(shown.get()) + " of " + DesignFactsViewModel.stitches(stitches());
    }

    /** The same, where there is little room. */
    public String showsShortly() {
        return number(shown.get()) + " of " + number(stitches());
    }

    /** The stitch number, for the right end of the timeline. */
    public static String stitch(int position) {
        return "Stitch " + number(position);
    }

    private static String number(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
