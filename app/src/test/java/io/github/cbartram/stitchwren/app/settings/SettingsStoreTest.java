// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsStoreTest {
    @TempDir
    Path folder;

    @Test
    void keepsEachGroupApart() throws Exception {
        SettingsStore store = new SettingsStore(Optional.of(folder));
        Properties library = new Properties();
        library.setProperty("folder.0", "C:\\Designs\\Roses");

        store.save("library", library);
        store.save("window", new Properties());

        assertThat(store.load("library")).isEqualTo(library);
        assertThat(store.load("window")).isEmpty();
    }

    @Test
    void givesNoValuesForADamagedFile() throws Exception {
        Files.writeString(folder.resolve("library.properties"), "folder.0=a\nfolder.1=\\uZZZZ");

        assertThat(new SettingsStore(Optional.of(folder)).load("library")).isEmpty();
    }

    @Test
    void readsAndWritesNothingWithoutAFolder() throws Exception {
        SettingsStore store = new SettingsStore(Optional.empty());
        Properties values = new Properties();
        values.setProperty("a", "b");

        store.save("library", values);

        assertThat(store.load("library")).isEmpty();
    }

    @Test
    void usesTheUsualFolderOfEachSystem() {
        assertThat(SettingsFolder.of("Mac OS X", "/Users/a", Map.of()))
                .isEqualTo(Path.of("/Users/a", "Library", "Application Support", "Stitchwren"));
        assertThat(SettingsFolder.of("Windows 11", "home", Map.of("APPDATA", "data")))
                .isEqualTo(Path.of("data", "Stitchwren"));
        assertThat(SettingsFolder.of("Windows 11", "home", Map.of()))
                .isEqualTo(Path.of("home", "AppData", "Roaming", "Stitchwren"));
        assertThat(SettingsFolder.of("Linux", "home", Map.of()))
                .isEqualTo(Path.of("home", ".config", "stitchwren"));
    }
}
