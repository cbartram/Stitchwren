// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.hoop.FrameTimes;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javafx.animation.AnimationTimer;

/**
 * Moves the hoop canvas along a fixed path, painting once in every frame, and reports the time between frames. A
 * {@link DragMeasurement} follows.
 */
final class DrawingMeasurement extends AnimationTimer {
    private static final double WARM_UP = 1;
    /** The first movement also waits for the Java compiler. */
    private static final double FIRST_WARM_UP = 5;
    private static final double SECONDS = 3;
    private static final double CLOSE_UP = 6;
    /** Enough for a slow computer, and short enough to notice when a picture never gets sharp. */
    private static final double MAX_WAIT = 5;

    private enum Movement {
        PAN_WHOLE("pan, whole hoop in view"),
        PAN_CLOSE("pan, close up"),
        ZOOM("zoom in and out");

        private final String title;

        Movement(String title) {
            this.title = title;
        }
    }

    private final HoopArea hoop;
    private final Consumer<List<String>> done;
    private final List<String> results = new ArrayList<>();
    private final FrameTimes times = new FrameTimes();
    private int movement;
    private double started = -1;
    private double stopped = -1;
    private double last;

    DrawingMeasurement(HoopArea hoop, Consumer<List<String>> done) {
        this.hoop = hoop;
        this.done = done;
        results.add(hoop.description());
    }

    @Override
    public void handle(long nanos) {
        double now = nanos / 1e9;
        if (started < 0) {
            started = now;
            times.clear();
        }
        Movement current = Movement.values()[movement];
        double elapsed = now - started - (movement == 0 ? FIRST_WARM_UP : WARM_UP);
        if (stopped < 0) {
            if (elapsed > 0) {
                times.add((now - last) * 1000);
            }
            last = now;
            if (elapsed <= SECONDS) {
                hoop.paint(view(current, Math.max(0, elapsed)), current == Movement.ZOOM);
                return;
            }
            stopped = now;
        }
        boolean sharp = hoop.paint(view(current, SECONDS), false);
        if (sharp || now - stopped > MAX_WAIT) {
            results.add(String.format(Locale.ROOT, "%-24s %s, sharp %s", current.title, times.summary(),
                    sharp ? String.format(Locale.ROOT, "after %.0f ms", (now - stopped) * 1000) : "never"));
            started = -1;
            stopped = -1;
            if (++movement == Movement.values().length) {
                stop();
                new DragMeasurement(hoop, results, done).start();
            }
        }
    }

    private HoopView view(Movement current, double time) {
        HoopView whole = hoop.wholeView();
        double turn = 2 * Math.PI * time / SECONDS;
        return switch (current) {
            case PAN_WHOLE -> moved(whole, 150 * Math.sin(2 * turn), 100 * Math.sin(3 * turn));
            case PAN_CLOSE -> moved(new HoopView(0, 0, whole.scale() * CLOSE_UP), 1200 * Math.sin(turn),
                    900 * Math.sin(2 * turn));
            // Ends at a scale that no earlier frame had, so the picture has to be drawn again.
            case ZOOM -> new HoopView(4, 4, whole.scale() * Math.pow(CLOSE_UP, 0.5 - 0.5 * Math.cos(1.7 * turn)));
        };
    }

    private static HoopView moved(HoopView view, double dx, double dy) {
        return new HoopView(view.centerX() - dx / view.scale(), view.centerY() - dy / view.scale(), view.scale());
    }
}
