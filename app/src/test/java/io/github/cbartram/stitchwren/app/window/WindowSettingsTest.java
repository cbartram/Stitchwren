// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.window;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WindowSettingsTest {
    private static final WindowBounds MAIN = new WindowBounds(0, 0, 1920, 1040);
    private static final WindowBounds SECOND = new WindowBounds(1920, 0, 1280, 1000);

    @TempDir
    Path folder;

    private SettingsStore store(Path in) {
        return new SettingsStore(Optional.of(in));
    }

    private SettingsStore damaged(byte[] content) throws IOException {
        Files.write(folder.resolve("window.properties"), content);
        return store(folder);
    }

    @Test
    void remembersWhatItSaved() throws Exception {
        SettingsStore store = store(folder.resolve("new folder"));
        WindowSettings settings = new WindowSettings(Optional.of(new WindowBounds(-10, 20.5, 900, 700)), true,
                new WindowSettings.Side(300, false), new WindowSettings.Side(200, true));

        settings.save(store);
        settings.save(store);

        assertThat(WindowSettings.load(store)).isEqualTo(settings);
    }

    @Test
    void givesTheDefaultsForAMissingOrDamagedFile() throws Exception {
        assertThat(WindowSettings.load(store(folder.resolve("none")))).isEqualTo(WindowSettings.defaults());
        assertThat(WindowSettings.load(damaged("x=\\uZZZZ".getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(WindowSettings.defaults());
        assertThat(WindowSettings.load(damaged(new byte[] {(byte) 0xFF, (byte) 0xFE, 0, 1})))
                .isEqualTo(WindowSettings.defaults());
    }

    @Test
    void skipsValuesThatMakeNoSense() throws Exception {
        String content = "x=NaN\ny=4\nwidth=Infinity\nheight=-5\nlibrary.width=wide\nproperties.width=333\n";

        WindowSettings settings = WindowSettings.load(damaged(content.getBytes(StandardCharsets.UTF_8)));

        assertThat(settings.bounds()).isEmpty();
        assertThat(settings.library()).isEqualTo(WindowSettings.defaults().library());
        assertThat(settings.properties()).isEqualTo(new WindowSettings.Side(333, true));
    }

    @Test
    void leavesAWindowThatIsOnAScreen() {
        WindowBounds window = new WindowBounds(2000, 100, 900, 700);

        assertThat(window.onto(List.of(MAIN, SECOND))).isEqualTo(window);
    }

    @Test
    void bringsAWindowBackWhenItsMonitorIsGone() {
        assertThat(new WindowBounds(2500, 100, 900, 700).onto(List.of(MAIN)))
                .isEqualTo(new WindowBounds(510, 170, 900, 700));
    }

    @Test
    void movesAndShrinksAWindowThatSticksOut() {
        assertThat(new WindowBounds(1500, -200, 900, 700).onto(List.of(MAIN)))
                .isEqualTo(new WindowBounds(1020, 0, 900, 700));
        assertThat(new WindowBounds(-50, 0, 3000, 2000).onto(List.of(MAIN))).isEqualTo(MAIN);
    }

    @Test
    void raisesAWindowThatIsTooSmallToUse() {
        assertThat(new WindowBounds(10, 10, 1, 1).atLeast(720, 480).onto(List.of(MAIN)))
                .isEqualTo(new WindowBounds(10, 10, 720, 480));
    }
}
