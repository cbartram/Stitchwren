// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.hoop.FrameTimes;
import io.github.cbartram.stitchwren.app.watch.Speed;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;
import javafx.animation.AnimationTimer;

/**
 * Drags the handle of the timeline and plays the design, and reports the time between frames and how many new pictures
 * the hoop got in a second.
 */
final class WatchMeasurement extends AnimationTimer {
    private static final double WARM_UP = 1;
    private static final double SECONDS = 3;

    private enum Movement {
        DRAG("drag the handle"),
        JUMP("jump to anywhere"),
        PLAY("play very fast");

        private final String title;

        Movement(String title) {
            this.title = title;
        }
    }

    private final HoopArea hoop;
    private final WatchViewModel watch;
    private final List<String> results;
    private final Consumer<List<String>> done;
    private final FrameTimes times = new FrameTimes();
    private final Random random = new Random(1);
    private int movement;
    private double started = -1;
    private double last;
    private int pictures;

    WatchMeasurement(HoopArea hoop, List<String> before, Consumer<List<String>> done) {
        this.hoop = hoop;
        this.watch = hoop.watch();
        this.results = new ArrayList<>(before);
        this.done = done;
    }

    @Override
    public void handle(long nanos) {
        double now = nanos / 1e9;
        Movement current = Movement.values()[movement];
        if (started < 0) {
            started = now;
            times.clear();
            pictures = -1;
            if (current == Movement.PLAY) {
                watch.moveTo(0);
                watch.speedProperty().set(Speed.VERY_FAST);
                watch.toggle(WatchViewModel.Direction.FORWARD);
            }
        }
        double elapsed = now - started - WARM_UP;
        if (elapsed > 0) {
            if (pictures < 0) {
                pictures = hoop.sewnPictures();
            } else {
                times.add((now - last) * 1000);
            }
        }
        last = now;
        int all = watch.stitches();
        if (current == Movement.DRAG) {
            watch.dragTo((int) (all * (0.5 + 0.45 * Math.sin(2 * Math.PI * (now - started) / SECONDS))));
        } else if (current == Movement.JUMP) {
            watch.dragTo(random.nextInt(Math.max(1, all)));
        }
        if (elapsed > SECONDS) {
            results.add(String.format(Locale.ROOT, "%-24s %s, %.0f pictures a second", current.title,
                    times.summary(), (hoop.sewnPictures() - pictures) / SECONDS));
            watch.showAll();
            started = -1;
            if (++movement == Movement.values().length) {
                stop();
                done.accept(results);
            }
        }
    }
}
