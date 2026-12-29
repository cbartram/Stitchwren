// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static io.github.cbartram.stitchwren.app.hoop.WheelGesture.Action.MOVE;
import static io.github.cbartram.stitchwren.app.hoop.WheelGesture.Action.NOTHING;
import static io.github.cbartram.stitchwren.app.hoop.WheelGesture.Action.ZOOM;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WheelTest {
    private final WheelGesture gesture = new WheelGesture();

    @Test
    void aMovingPictureCoastsOn() {
        assertThat(gesture.action(WheelSettings.Use.MOVE, false, false, false)).isEqualTo(MOVE);
        assertThat(gesture.action(WheelSettings.Use.MOVE, false, true, false)).isEqualTo(MOVE);
        assertThat(gesture.action(WheelSettings.Use.MOVE, true, true, false)).isEqualTo(MOVE);
    }

    @Test
    void aZoomEndsWithTheFingers() {
        assertThat(gesture.action(WheelSettings.Use.MOVE, true, false, false)).isEqualTo(ZOOM);
        assertThat(gesture.action(WheelSettings.Use.MOVE, false, true, false)).isEqualTo(NOTHING);
        assertThat(gesture.action(WheelSettings.Use.ZOOM, false, false, false)).isEqualTo(ZOOM);
        assertThat(gesture.action(WheelSettings.Use.ZOOM, false, true, false)).isEqualTo(NOTHING);
        assertThat(gesture.action(WheelSettings.Use.ZOOM, true, false, false)).isEqualTo(ZOOM);
    }

    @Test
    void nothingScrollsWhileTheFingersPinch() {
        assertThat(gesture.action(WheelSettings.Use.MOVE, false, false, true)).isEqualTo(NOTHING);
        assertThat(gesture.action(WheelSettings.Use.ZOOM, false, false, true)).isEqualTo(NOTHING);
        assertThat(gesture.action(WheelSettings.Use.MOVE, true, false, true)).isEqualTo(ZOOM);
    }

    @Test
    void theChoiceIsKept(@TempDir Path folder) throws IOException {
        SettingsStore store = new SettingsStore(Optional.of(folder));
        assertThat(WheelSettings.load(store)).isEqualTo(WheelSettings.defaults());
        WheelSettings chosen = new WheelSettings(WheelSettings.Use.ZOOM, WheelSettings.Speed.FAST);

        chosen.save(store);

        assertThat(WheelSettings.load(store)).isEqualTo(chosen);
        Files.writeString(folder.resolve("hoop.properties"), "wheel=sideways\n");
        assertThat(WheelSettings.load(store)).isEqualTo(WheelSettings.defaults());
    }
}
