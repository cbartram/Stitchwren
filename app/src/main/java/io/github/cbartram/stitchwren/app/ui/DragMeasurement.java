// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.Arranger;
import io.github.cbartram.stitchwren.app.arrange.FrameBox;
import io.github.cbartram.stitchwren.app.hoop.FrameTimes;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Handle;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import javafx.animation.AnimationTimer;

/**
 * Drags a design with a second one beside it, painting once in every frame, and reports the time between frames for a
 * move, a turn and a change of size. It also says how long the picture of the drag took to appear, and how long the
 * hoop took to be sharp again after it.
 */
final class DragMeasurement extends AnimationTimer {
    private static final double SECONDS = 3;
    private static final double MAX_WAIT = 10;
    /** How far the pointer goes, in pixels. */
    private static final double REACH = 120;

    private enum Drag {
        MOVE("drag, move", null),
        TURN("drag, turn", Handle.TURN),
        RESIZE("drag, resize", Handle.BOTTOM_RIGHT);

        private final String title;
        private final Handle handle;

        Drag(String title, Handle handle) {
            this.title = title;
            this.handle = handle;
        }
    }

    private enum Step {
        SET_UP,
        PRESS,
        WAIT_FOR_PICTURE,
        MOVE,
        WAIT_FOR_TILES,
        UNDO
    }

    private final HoopArea hoop;
    private final List<String> results;
    private final Consumer<List<String>> done;
    private final FrameTimes times = new FrameTimes();
    private Step step = Step.SET_UP;
    private Drag drag = Drag.MOVE;
    private double since = -1;
    private double last;
    private double appeared;
    private double[] from;

    DragMeasurement(HoopArea hoop, List<String> results, Consumer<List<String>> done) {
        this.hoop = hoop;
        this.results = results;
        this.done = done;
        arrange();
    }

    /** Puts two designs side by side, at half their size so that both lie in a small field, and picks the first. */
    private void arrange() {
        DesignViewModel designs = hoop.designs();
        if (designs.documentProperty().get().objects().size() == 1) {
            designs.copy(List.of(designs.documentProperty().get().objects().getFirst().id()));
            Map<ObjectId, Transform> beside = new LinkedHashMap<>();
            double x = -25;
            for (DesignObject object : designs.documentProperty().get().objects()) {
                beside.put(object.id(), Transform.IDENTITY.scaledTo(0.5).movedTo(x, 0));
                x += 50;
            }
            designs.transform("Place side by side", beside);
        }
        designs.pickDesigns(List.of(designs.documentProperty().get().objects().getFirst().id()));
    }

    @Override
    public void handle(long nanos) {
        double now = nanos / 1e9;
        if (since < 0) {
            since = now;
        }
        double elapsed = now - since;
        switch (step) {
            case SET_UP -> {
                if (ready() || elapsed > MAX_WAIT) {
                    hoop.paint(hoop.wholeView(), false);
                    next(Step.PRESS, now);
                }
            }
            case PRESS -> {
                // The pictures of a drag are drawn ahead after a pick, which a person also waits for.
                if (elapsed > 1) {
                    from = grab();
                    hoop.press(from[0], from[1], Arranger.Button.PRIMARY);
                    hoop.drag(from[0] + 6, from[1] + 6, Arranger.Modifiers.NONE);
                    next(Step.WAIT_FOR_PICTURE, now);
                }
            }
            case WAIT_FOR_PICTURE -> {
                if (hoop.showsDragPictures() || elapsed > MAX_WAIT) {
                    appeared = elapsed;
                    times.clear();
                    last = now;
                    next(Step.MOVE, now);
                }
            }
            case MOVE -> {
                if (elapsed > 0) {
                    times.add((now - last) * 1000);
                }
                last = now;
                double turn = 2 * Math.PI * Math.min(elapsed, SECONDS) / SECONDS;
                hoop.drag(from[0] + REACH * Math.sin(turn) + 30, from[1] + REACH * Math.sin(2 * turn) / 2 + 30,
                        Arranger.Modifiers.NONE);
                hoop.paint(hoop.view(), false);
                if (elapsed >= SECONDS) {
                    hoop.release(from[0] + 30, from[1] + 30, Arranger.Modifiers.NONE);
                    next(Step.WAIT_FOR_TILES, now);
                }
            }
            case WAIT_FOR_TILES -> {
                if (ready() || elapsed > MAX_WAIT) {
                    results.add(String.format(Locale.ROOT, "%-24s %s, picture after %.0f ms, sharp %s", drag.title,
                            times.summary(), appeared * 1000,
                            ready() ? String.format(Locale.ROOT, "after %.0f ms", elapsed * 1000) : "never"));
                    hoop.designs().undo();
                    next(Step.UNDO, now);
                }
            }
            case UNDO -> {
                if (ready() || elapsed > MAX_WAIT) {
                    if (drag.ordinal() + 1 < Drag.values().length) {
                        drag = Drag.values()[drag.ordinal() + 1];
                        next(Step.PRESS, now);
                    } else {
                        stop();
                        done.accept(results);
                    }
                }
            }
        }
    }

    private void next(Step following, double now) {
        step = following;
        since = now;
    }

    private boolean ready() {
        DesignViewModel designs = hoop.designs();
        return designs.planIsCurrent() && hoop.outlines().arrangement().waiting().isEmpty()
                && hoop.settledProperty().get() && hoop.drawnPlanProperty().get() == designs.planProperty().get();
    }

    /** Where the pointer takes hold, in the hoop area. */
    private double[] grab() {
        FrameBox box = hoop.pickedFrames().getFirst().box();
        Point at = drag.handle == null ? box.middle() : box.at(drag.handle);
        HoopView view = hoop.view();
        return new double[] {(at.x() - view.centerX()) * view.scale() + hoop.getWidth() / 2,
                (at.y() - view.centerY()) * view.scale() + hoop.getHeight() / 2};
    }
}
