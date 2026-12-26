// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Moves the view along the same path for each painter and records the frame times.
 */
final class Measurement {
    private static final double WARM_UP = 1;
    /** The first run also waits for the Java compiler. */
    private static final double FIRST_WARM_UP = 5;
    private static final double SECONDS = 3;
    private static final double CLOSE_UP = 6;
    /** Enough for a slow painter, and short enough to notice when a picture never gets sharp. */
    private static final double MAX_WAIT = 5;

    private enum Movement {
        PAN_WHOLE("pan, whole design in view"),
        PAN_CLOSE("pan, close up"),
        ZOOM("zoom in and out");

        private final String title;

        Movement(String title) {
            this.title = title;
        }
    }

    private record Run(DrawMode mode, Movement movement) {
    }

    private final Deque<Run> runs = new ArrayDeque<>();
    private final List<String> results = new ArrayList<>();
    private final FrameTimes times = new FrameTimes(20_000);
    private final double width;
    private final double height;
    private double started = -1;
    private double stopped = -1;
    private double last;

    /** What to show next. */
    record Step(DrawMode mode, View view, boolean zooming) {
    }

    Measurement(double width, double height) {
        this.width = width;
        this.height = height;
        // The slower one goes last, because its unfinished frames would spoil the numbers of the next.
        for (DrawMode mode : List.of(DrawMode.TILES, DrawMode.CANVAS)) {
            for (Movement movement : Movement.values()) {
                runs.add(new Run(mode, movement));
            }
        }
    }

    boolean finished() {
        return runs.isEmpty();
    }

    List<String> results() {
        return results;
    }

    /**
     * @param now   seconds
     * @param sharp whether the last frame showed a complete picture
     */
    Step advance(double now, boolean sharp) {
        if (started < 0) {
            started = now;
            times.clear();
        }
        Run run = runs.getFirst();
        double elapsed = now - started - (results.isEmpty() ? FIRST_WARM_UP : WARM_UP);
        if (elapsed > 0 && stopped < 0) {
            times.add((now - last) * 1000);
        }
        last = now;
        if (elapsed > SECONDS && stopped < 0) {
            stopped = now;
            return new Step(run.mode, view(run.movement, SECONDS), false);
        }
        if (stopped >= 0) {
            boolean settled = sharp && now > stopped;
            if (settled || now - stopped > MAX_WAIT) {
                results.add(String.format(Locale.ROOT, "%-16s %-26s %s, sharp after %4.0f ms", run.mode.title(),
                        run.movement.title, times.summary(), settled ? (now - stopped) * 1000 : -1));
                runs.removeFirst();
                started = -1;
                stopped = -1;
            }
            return new Step(run.mode, view(run.movement, SECONDS), false);
        }
        return new Step(run.mode, view(run.movement, elapsed),
                run.movement == Movement.ZOOM);
    }

    private View view(Movement movement, double time) {
        View whole = View.fit(width, height, Painter.FIELD_MM);
        double turn = 2 * Math.PI * time / SECONDS;
        return switch (movement) {
            case PAN_WHOLE -> whole.pan(150 * Math.sin(2 * turn), 100 * Math.sin(3 * turn));
            case PAN_CLOSE -> new View(0, 0, whole.scale() * CLOSE_UP)
                    .pan(1200 * Math.sin(turn), 900 * Math.sin(2 * turn));
            // Ends at a scale that no earlier frame had, so the picture has to be drawn again.
            case ZOOM -> new View(4, 4, whole.scale() * Math.pow(CLOSE_UP, 0.5 - 0.5 * Math.cos(1.7 * turn)));
        };
    }
}
