// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VolumeWatcherTest {
    private static final Volume STICK = new Volume("id", "STICK", Path.of("stick"), "FAT32", 10, 5);

    private final Computer computer = new Computer();
    private final List<List<Volume>> heard = new ArrayList<>();

    @Test
    void tellsAtTheStartAndWhenADriveComesOrGoes() {
        try (VolumeWatcher watcher = new VolumeWatcher(computer, heard::add)) {
            watcher.look();
            watcher.look();
            computer.plug(STICK);
            watcher.look();
            computer.pull();
            watcher.look();

            assertThat(heard).containsExactly(List.of(), List.of(STICK), List.of());
        }
    }

    @Test
    void listsOnlyWhenSomethingIsMountedOrTimeHasPassed() {
        try (VolumeWatcher watcher = new VolumeWatcher(computer, heard::add)) {
            for (int i = 0; i < 15; i++) {
                watcher.look();
            }
            assertThat(computer.lists).isEqualTo(1);
            watcher.look();
            assertThat(computer.lists).isEqualTo(2);
        }
    }

    @Test
    void keepsWatchingAfterFailures() {
        try (VolumeWatcher watcher = new VolumeWatcher(computer, drives -> {
            heard.add(drives);
            throw new IllegalStateException("a listener with a bug");
        })) {
            computer.broken = true;
            watcher.look();
            assertThat(heard).isEmpty();
            computer.broken = false;
            watcher.look();
            computer.plug(STICK);
            watcher.look();

            assertThat(heard).containsExactly(List.of(), List.of(STICK));
        }
    }

    @Test
    void tellsNothingOnceClosed() {
        VolumeWatcher watcher = new VolumeWatcher(computer, heard::add);
        watcher.close();
        watcher.refresh();
        watcher.look();

        assertThat(heard).isEmpty();
    }

    private static final class Computer implements VolumeService {
        private List<Volume> drives = List.of();
        private Set<String> mounted = Set.of();
        private boolean broken;
        private int lists;

        void plug(Volume volume) {
            drives = List.of(volume);
            mounted = Set.of(volume.name());
        }

        void pull() {
            drives = List.of();
            mounted = Set.of();
        }

        @Override
        public List<Volume> drives() throws IOException {
            if (broken) {
                throw new IOException("no answer");
            }
            lists++;
            return drives;
        }

        @Override
        public EjectResult eject(Volume volume) {
            return new EjectResult.Done();
        }

        @Override
        public Set<String> mounted() {
            return mounted;
        }
    }
}
