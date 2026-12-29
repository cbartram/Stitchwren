// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.io.IOException;
import java.util.Arrays;
import java.util.Properties;

/**
 * What the wheel over the hoop does, and how fast. The fingers on a trackpad count as the wheel.
 */
public record WheelSettings(Use use, Speed speed) {
    private static final String NAME = "hoop";

    /** What the wheel does without Ctrl or Command, which always zoom. */
    public enum Use {
        MOVE("Moves the design"), ZOOM("Zooms");

        private final String title;

        Use(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    public enum Speed {
        SLOW("Slow", 0.5), NORMAL("Normal", 1), FAST("Fast", 2);

        private final String title;
        private final double factor;

        Speed(String title, double factor) {
            this.title = title;
            this.factor = factor;
        }

        public String title() {
            return title;
        }

        /** What a distance that the wheel reports is multiplied with. */
        public double factor() {
            return factor;
        }
    }

    public static WheelSettings defaults() {
        return new WheelSettings(Use.MOVE, Speed.NORMAL);
    }

    /** Never fails. A missing or unknown value gives the default. */
    public static WheelSettings load(SettingsStore store) {
        Properties values = store.load(NAME);
        return new WheelSettings(
                named(Use.values(), values.getProperty("wheel"), defaults().use),
                named(Speed.values(), values.getProperty("wheel.speed"), defaults().speed));
    }

    public void save(SettingsStore store) throws IOException {
        Properties values = new Properties();
        values.setProperty("wheel", use.name());
        values.setProperty("wheel.speed", speed.name());
        store.save(NAME, values);
    }

    private static <E extends Enum<E>> E named(E[] all, String name, E fallback) {
        return Arrays.stream(all).filter(value -> value.name().equals(name)).findFirst().orElse(fallback);
    }
}
