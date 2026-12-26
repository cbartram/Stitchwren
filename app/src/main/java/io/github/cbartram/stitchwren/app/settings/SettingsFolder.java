// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.settings;

import java.nio.file.Path;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The folder where each system expects an app to keep its settings.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SettingsFolder {
    public static Path current() {
        return of(System.getProperty("os.name"), System.getProperty("user.home"), System.getenv());
    }

    static Path of(String system, String home, Map<String, String> environment) {
        if (system.startsWith("Mac")) {
            return Path.of(home, "Library", "Application Support", "Stitchwren");
        }
        if (system.startsWith("Windows")) {
            String data = environment.getOrDefault("APPDATA", "");
            return data.isBlank() ? Path.of(home, "AppData", "Roaming", "Stitchwren") : Path.of(data, "Stitchwren");
        }
        String config = environment.getOrDefault("XDG_CONFIG_HOME", "");
        return config.isBlank() ? Path.of(home, ".config", "stitchwren") : Path.of(config, "stitchwren");
    }
}
