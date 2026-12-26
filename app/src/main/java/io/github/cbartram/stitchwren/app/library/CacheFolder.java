// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import java.nio.file.Path;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The folder for thumbnails, where each system expects what can be deleted at any time.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class CacheFolder {
    public static Path current() {
        return of(System.getProperty("os.name"), System.getProperty("user.home"), System.getenv());
    }

    static Path of(String system, String home, Map<String, String> environment) {
        if (system.startsWith("Mac")) {
            return Path.of(home, "Library", "Caches", "Stitchwren", "thumbnails");
        }
        if (system.startsWith("Windows")) {
            String data = environment.getOrDefault("LOCALAPPDATA", "");
            Path local = data.isBlank() ? Path.of(home, "AppData", "Local") : Path.of(data);
            return local.resolve(Path.of("Stitchwren", "Cache", "thumbnails"));
        }
        String cache = environment.getOrDefault("XDG_CACHE_HOME", "");
        Path base = cache.isBlank() ? Path.of(home, ".cache") : Path.of(cache);
        return base.resolve(Path.of("stitchwren", "thumbnails"));
    }
}
