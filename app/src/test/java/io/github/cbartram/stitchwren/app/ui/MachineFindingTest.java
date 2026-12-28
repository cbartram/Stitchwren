// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.ExportViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.RememberedMachines;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.usb.EjectResult;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MachineFindingTest {
    /** The dialog's way takes over a held Enter, see HeldEnterTest, so the menu must not go around it. */
    @Test
    void theMenuItemGoesTheWayOfTheOpenDialog() {
        MachineFinding finding = new MachineFinding(null,
                new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)),
                new RememberedMachines(new SettingsStore(Optional.empty())), Runnable::run, null);
        List<String> ways = new ArrayList<>();
        finding.menuGoesThrough(() -> ways.add("dialog"));

        finding.fileItems().getFirst().fire();

        assertThat(ways).containsExactly("dialog");
    }

    /** The way of the dialog, from the menu item on, with a search that is closed without a pick. */
    @Test
    void theMenuItemLeavesTheChosenPlaceWhenNothingIsPicked(@TempDir Path folder) {
        RememberedMachines memory = new RememberedMachines(new SettingsStore(Optional.empty()));
        memory.remember(new RememberedMachine("192.168.1.50", "FAKE", "SE700", "56", "a".repeat(64),
                OptionalDouble.empty(), OptionalDouble.empty()));
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
        ExportViewModel export = new ExportViewModel(designs, machines, new NoDrives(), Disk.system(),
                Runnable::run, Runnable::run, Runnable::run, new ExportViewModel.Wireless(memory,
                        (machine, design, progress) -> {
                            throw new AssertionError("Nothing is sent");
                        }, Runnable::run));
        export.start();
        export.select(new ExportViewModel.Destination.Folder(folder));
        MachineFinding finding = new MachineFinding(null, machines, memory, Runnable::run, null);
        finding.menuGoesThrough(() -> export.lookForMachine(() -> false));

        finding.fileItems().getFirst().fire();

        assertThat(export.destinationProperty().get()).isEqualTo(new ExportViewModel.Destination.Folder(folder));
    }

    private static final class NoDrives implements VolumeService {
        @Override
        public List<Volume> drives() {
            return List.of();
        }

        @Override
        public EjectResult eject(Volume volume) {
            return new EjectResult.Done();
        }

        @Override
        public Set<String> mounted() {
            return Set.of();
        }
    }
}
