// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.window;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.io.IOException;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Properties;

/**
 * What the window remembers between starts.
 *
 * @param bounds the place and size of the window when it isn't maximized, empty on the first start
 */
public record WindowSettings(Optional<WindowBounds> bounds, boolean maximized, Side library, Side properties) {
    private static final String NAME = "window";

    /**
     * One of the side areas.
     */
    public record Side(double width, boolean shown) {
    }

    public static WindowSettings defaults() {
        return new WindowSettings(Optional.empty(), false, new Side(220, true), new Side(280, true));
    }

    /** Never fails. A missing or damaged file gives the defaults, for all values or for the damaged ones. */
    public static WindowSettings load(SettingsStore store) {
        Properties values = store.load(NAME);
        OptionalDouble x = number(values, "x");
        OptionalDouble y = number(values, "y");
        OptionalDouble width = number(values, "width");
        OptionalDouble height = number(values, "height");
        Optional<WindowBounds> bounds = Optional.empty();
        if (x.isPresent() && y.isPresent() && width.orElse(0) > 0 && height.orElse(0) > 0) {
            bounds = Optional.of(new WindowBounds(x.getAsDouble(), y.getAsDouble(), width.getAsDouble(),
                    height.getAsDouble()));
        }
        WindowSettings defaults = defaults();
        return new WindowSettings(bounds, Boolean.parseBoolean(values.getProperty("maximized")),
                side(values, "library", defaults.library), side(values, "properties", defaults.properties));
    }

    public void save(SettingsStore store) throws IOException {
        Properties values = new Properties();
        bounds.ifPresent(window -> {
            values.setProperty("x", Double.toString(window.x()));
            values.setProperty("y", Double.toString(window.y()));
            values.setProperty("width", Double.toString(window.width()));
            values.setProperty("height", Double.toString(window.height()));
        });
        values.setProperty("maximized", Boolean.toString(maximized));
        values.setProperty("library.width", Double.toString(library.width));
        values.setProperty("library.shown", Boolean.toString(library.shown));
        values.setProperty("properties.width", Double.toString(properties.width));
        values.setProperty("properties.shown", Boolean.toString(properties.shown));
        store.save(NAME, values);
    }

    private static Side side(Properties values, String name, Side fallback) {
        String shown = values.getProperty(name + ".shown");
        return new Side(number(values, name + ".width").orElse(fallback.width),
                shown == null ? fallback.shown : !shown.equals("false"));
    }

    private static OptionalDouble number(Properties values, String key) {
        try {
            double value = Double.parseDouble(values.getProperty(key, ""));
            return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }
}
