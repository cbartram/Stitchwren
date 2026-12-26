// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Asks diskutil. A volume is offered only if it is on a physical external disk, diskutil says that the disk is
 * connected by USB and isn't internal or virtual, and it is mounted directly below /Volumes. APFS volumes are not
 * offered, and neither are partitions that the system keeps for itself, such as EFI. A whole disk is left out, because
 * an eject takes all of it, if one of its volumes shows Time Machine backups or if it has a part that can't be looked
 * into and may hold them: APFS, Core Storage or HFS+ that isn't mounted. When Time Machine can't be asked, HFS+ volumes
 * are left out.
 */
final class MacVolumeService extends AbstractVolumeService implements RetryingVolumeService {
    private static final String DISKUTIL = "/usr/sbin/diskutil";
    private static final String TMUTIL = "/usr/bin/tmutil";
    private static final Duration ASK_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration EJECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Pattern DEVICE = Pattern.compile("(disk\\d+)(s\\d+)*");
    private static final Set<String> FILE_SYSTEMS = Set.of("msdos", "exfat", "ntfs", "hfs");
    /** Partition types, in lower case, that are not meant for a person's files. */
    private static final Set<String> SYSTEM_PARTITIONS = Set.of("efi", "microsoft reserved", "windows recovery",
            "apple_boot", "apple_apfs_isc", "apple_apfs_recovery", "apple_kernelcoredump", "linux_swap", "0x27",
            "0xef");
    private static final List<String> BACKUP_MARKS = List.of("Backups.backupdb", "backup_manifest.plist");
    private static final List<String> BUSY_WORDS =
            List.of("in use", "busy", "dissented", "could not be unmounted", "couldn't be unmounted");

    private final ProgramRunner runner;
    private final FileSystem files;
    private final DiskSpace space;

    MacVolumeService(ProgramRunner runner, FileSystem files, DiskSpace space) {
        this.runner = runner;
        this.files = files;
        this.space = space;
    }

    @Override
    public List<Volume> drives() throws IOException {
        return listing().drives();
    }

    @Override
    public Listing listing() throws IOException {
        Map<?, ?> list = ask(DISKUTIL, "list", "-plist", "external", "physical");
        if (!(list.get("AllDisksAndPartitions") instanceof List<?> disks)) {
            throw new IOException("diskutil listed no disks in the expected form");
        }
        List<List<Map<?, ?>>> found = new ArrayList<>();
        for (Object disk : disks) {
            if (disk instanceof Map<?, ?> whole) {
                List<Map<?, ?>> entries = entries(whole);
                if (entries.stream().anyMatch(entry -> mountPoint(entry).isPresent())) {
                    found.add(entries);
                }
            }
        }
        if (found.isEmpty()) {
            return new Listing(List.of(), true);
        }
        Optional<Set<String>> backups = timeMachineDestinations();
        List<Volume> drives = new ArrayList<>();
        boolean complete = true;
        for (List<Map<?, ?>> entries : found) {
            if (mayHoldBackups(entries, backups.orElse(Set.of()))) {
                continue;
            }
            for (Map<?, ?> entry : entries) {
                if (mountPoint(entry).isPresent() && !isSystemPartition(entry)
                        && entry.get("DeviceIdentifier") instanceof String device && DEVICE.matcher(device).matches()) {
                    try {
                        volume(device, backups).ifPresent(drives::add);
                    } catch (IOException e) {
                        // Left out for now.
                        complete = false;
                    }
                }
            }
        }
        return new Listing(drives, complete);
    }

    @Override
    public Set<String> mounted() throws IOException {
        try (Stream<Path> volumes = Files.list(files.getPath("/Volumes"))) {
            return volumes.map(Path::toString).collect(Collectors.toSet());
        }
    }

    @Override
    EjectResult ejectListed(Volume volume) throws IOException {
        Matcher device = DEVICE.matcher(volume.id().split(" ", 2)[0]);
        if (!device.matches()) {
            return new EjectResult.Failed("Stitchwren doesn't know this drive.");
        }
        ProgramRunner.Result result = runner.run(List.of(DISKUTIL, "eject", device.group(1)), EJECT_TIMEOUT);
        if (result.exitCode() == 0) {
            return new EjectResult.Done();
        }
        String said = (result.outputText() + result.errorText()).toLowerCase(Locale.ROOT);
        if (BUSY_WORDS.stream().anyMatch(said::contains)) {
            return new EjectResult.StillInUse();
        }
        return new EjectResult.Failed("The Mac couldn't eject the drive. Eject it in the Finder.");
    }

    /** The disk itself and its partitions. */
    private static List<Map<?, ?>> entries(Map<?, ?> disk) {
        List<Map<?, ?>> entries = new ArrayList<>();
        entries.add(disk);
        if (disk.get("Partitions") instanceof List<?> partitions) {
            for (Object partition : partitions) {
                if (partition instanceof Map<?, ?> entry) {
                    entries.add(entry);
                }
            }
        }
        return entries;
    }

    private static boolean isSystemPartition(Map<?, ?> entry) {
        return entry.get("Content") instanceof String content
                && SYSTEM_PARTITIONS.contains(content.toLowerCase(Locale.ROOT));
    }

    private static Optional<String> mountPoint(Map<?, ?> entry) {
        return entry.get("MountPoint") instanceof String point && !point.isEmpty() ? Optional.of(point)
                : Optional.empty();
    }

    private boolean mayHoldBackups(List<Map<?, ?>> entries, Set<String> destinations) {
        for (Map<?, ?> entry : entries) {
            Object content = entry.get("Content");
            Optional<String> point = mountPoint(entry);
            if ("Apple_APFS".equals(content) || "Apple_CoreStorage".equals(content)
                    || "Apple_HFS".equals(content) && point.isEmpty()
                    || point.isPresent() && (destinations.contains(point.get()) || !unmarked(point.get()))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a volume surely has no sign of backups on it. A mark that can't be ruled out counts as there. */
    private boolean unmarked(String point) {
        try {
            Path path = files.getPath(point);
            return BACKUP_MARKS.stream().allMatch(mark -> Files.notExists(path.resolve(mark)));
        } catch (InvalidPathException e) {
            return false;
        }
    }

    /**
     * The volume, or nothing if it isn't surely a USB drive.
     *
     * @throws IOException if the volume or its size can't be asked for
     */
    private Optional<Volume> volume(String device, Optional<Set<String>> backups) throws IOException {
        try {
            Map<?, ?> info = ask(DISKUTIL, "info", "-plist", device);
            if (!device.equals(info.get("DeviceIdentifier"))
                    || !"USB".equals(info.get("BusProtocol"))
                    || !Boolean.FALSE.equals(info.get("Internal"))
                    || "Virtual".equals(info.get("VirtualOrPhysical"))
                    || !(info.get("FilesystemType") instanceof String type && FILE_SYSTEMS.contains(type))
                    || !(info.get("MountPoint") instanceof String point)) {
                return Optional.empty();
            }
            Path path = files.getPath(point);
            if (!files.getPath("/Volumes").equals(path.getParent()) || !path.equals(path.normalize())
                    || type.equals("hfs") && backups.isEmpty()
                    || backups.orElse(Set.of()).contains(point) || !unmarked(point)) {
                return Optional.empty();
            }
            DiskSpace.Space bytes = space.of(path);
            if (bytes.size() <= 0) {
                throw new IOException("No size for " + device);
            }
            String uuid = info.get("VolumeUUID") instanceof String id ? id : "";
            String name = info.get("VolumeName") instanceof String text ? text : "";
            return Optional.of(new Volume(device + " " + uuid, name, path, fileSystem(type, info), bytes.size(),
                    bytes.free()));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    private static String fileSystem(String type, Map<?, ?> info) {
        return switch (type) {
            case "msdos" -> {
                String name = String.valueOf(info.get("FilesystemName"));
                yield name.contains("FAT32") ? "FAT32" : name.contains("FAT16") ? "FAT16" : "FAT";
            }
            case "exfat" -> "exFAT";
            case "ntfs" -> "NTFS";
            default -> "HFS+";
        };
    }

    /** Where Time Machine says it keeps backups, or nothing if it gives no readable answer. */
    private Optional<Set<String>> timeMachineDestinations() {
        try {
            Set<String> places = new HashSet<>();
            if (ask(TMUTIL, "destinationinfo", "-X").get("Destinations") instanceof List<?> destinations) {
                for (Object destination : destinations) {
                    if (destination instanceof Map<?, ?> entry && entry.get("MountPoint") instanceof String point) {
                        places.add(point);
                    }
                }
            }
            return Optional.of(places);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private Map<?, ?> ask(String... command) throws IOException {
        ProgramRunner.Result result = runner.run(List.of(command), ASK_TIMEOUT);
        if (result.exitCode() != 0) {
            throw new IOException(command[0] + " failed with exit code " + result.exitCode());
        }
        return PropertyList.parse(result.output());
    }
}
