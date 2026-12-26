// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.util.List;
import java.util.Set;

/**
 * The USB drives of this computer. Every method blocks while the system answers, for seconds at worst, so none of them
 * belongs on the JavaFX thread. All methods may be called from several threads.
 */
public interface VolumeService {
    /**
     * The mounted volumes on USB drives. Internal disks, network drives, Time Machine disks and disk images are never
     * among them, and neither is anything the system's answer leaves doubt about.
     *
     * @return the drives, empty if there is none
     * @throws IOException if the system can't be asked
     */
    List<Volume> drives() throws IOException;

    /**
     * Ejects the drive that holds a volume, with every volume on it. Nothing happens if the drive at that place is no
     * longer the one that was listed.
     */
    EjectResult eject(Volume volume);

    /**
     * The places where something is mounted now. It is cheap to ask, unlike {@link #drives()}, and a change means that
     * the drives may have changed.
     */
    Set<String> mounted() throws IOException;

    /** The service for the system the app runs on. A system other than macOS and Windows has no drives. */
    static VolumeService forThisComputer() {
        String system = System.getProperty("os.name");
        if (system.startsWith("Mac")) {
            return new MacVolumeService(new ProcessRunner(), FileSystems.getDefault(), DiskSpace.ofFileStore());
        }
        if (system.startsWith("Windows")) {
            String root = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
            return new WindowsVolumeService(new ProcessRunner(), root, FileSystems.getDefault());
        }
        return new NoVolumeService();
    }
}
