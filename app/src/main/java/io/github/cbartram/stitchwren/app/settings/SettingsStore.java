// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.settings;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.Properties;

/**
 * Keeps named groups of values, each in a file of its own in the settings folder. Without a folder nothing is read and
 * nothing is written.
 */
public record SettingsStore(Optional<Path> folder) {
    private static final long MAX_FILE_SIZE = 1024 * 1024;

    /** Never fails. A missing or damaged file gives no values. */
    public Properties load(String name) {
        Properties values = new Properties();
        Optional<Path> file = folder.map(path -> file(path, name));
        try {
            if (file.isEmpty() || !Files.isRegularFile(file.get()) || Files.size(file.get()) > MAX_FILE_SIZE) {
                return values;
            }
            try (Reader in = Files.newBufferedReader(file.get(), StandardCharsets.UTF_8)) {
                values.load(in);
            }
        } catch (IOException | IllegalArgumentException e) {
            return new Properties();
        }
        return values;
    }

    /** Replaces the values of a group, and never leaves half a file. */
    public void save(String name, Properties values) throws IOException {
        if (folder.isEmpty()) {
            return;
        }
        Files.createDirectories(folder.get());
        Path temporary = Files.createTempFile(folder.get(), name, ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                values.store(out, "Stitchwren " + name);
            }
            Files.move(temporary, file(folder.get(), name), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Path file(Path folder, String name) {
        return folder.resolve(name + ".properties");
    }
}
