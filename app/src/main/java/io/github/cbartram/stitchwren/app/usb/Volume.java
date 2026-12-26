// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/**
 * A mounted volume on a USB drive.
 *
 * @param id         tells this volume apart from another one that later gets the same path
 * @param name       the name of the drive, as its owner gave it; it can hold any character and may be empty
 * @param path       the top folder of the drive
 * @param fileSystem such as FAT32 or exFAT
 * @param size       the size in bytes
 * @param free       the free space in bytes when the drive was listed
 */
public record Volume(String id, String name, Path path, String fileSystem, long size, long free) {
    private static final long ADVISED_SIZE = 32L << 30;
    private static final Set<String> ADVISED_FILE_SYSTEMS = Set.of("FAT32");

    /**
     * Advice for a drive that the machine might not read. Nobody has confirmed it for the machine, so it is a hint and
     * never a reason to refuse the drive.
     */
    public Optional<String> hint() {
        if (ADVISED_FILE_SYSTEMS.contains(fileSystem) && size <= ADVISED_SIZE) {
            return Optional.empty();
        }
        return Optional.of("If the machine doesn't find this drive, try one that is formatted as FAT32 "
                + "and holds 32 GB or less.");
    }

    /** Whether both describe the same volume. The free space may differ. */
    public boolean isSameDrive(Volume other) {
        return id.equals(other.id) && name.equals(other.name) && path.equals(other.path) && size == other.size;
    }
}
