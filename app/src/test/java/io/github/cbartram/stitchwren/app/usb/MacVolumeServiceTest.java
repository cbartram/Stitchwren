// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The output of diskutil and tmutil here is written by hand from the documented structure of their property lists. None
 * of it was recorded on a Mac. The file system is a zip file, which has the paths of a Mac on every system.
 */
class MacVolumeServiceTest {
    private static final String NO_TIME_MACHINE = "tmutil: No destinations configured.\n";

    @TempDir
    Path temporary;

    private FileSystem files;
    /** What diskutil info says, by device. */
    private final Map<String, Object> infos = new LinkedHashMap<>();
    private Object timeMachine = NO_TIME_MACHINE;
    private Object eject = "Disk disk4 ejected\n";
    /** More partitions of disk4, as diskutil list prints them. */
    private String siblings = "";
    /** Replaces the list that is made from the infos. */
    private String listed;
    private final FakeRunner runner = new FakeRunner(this::answer);

    @BeforeEach
    void open() throws IOException {
        URI zip = URI.create("jar:" + temporary.resolve("mac.zip").toUri());
        files = FileSystems.newFileSystem(zip, Map.of("create", "true"));
        Files.createDirectory(files.getPath("/Volumes"));
    }

    @AfterEach
    void close() throws IOException {
        files.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MY STICK", "Mom's \"best\" designs", "Bögen é à", "; rm -rf ~", "A & <B>", "$(reboot)"})
    void readsAnyNameAsItIs(String name) throws IOException {
        usbStick("disk4s1", name);

        assertThat(service().drives()).containsExactly(new Volume("disk4s1 UUID-disk4s1", name,
                files.getPath("/Volumes/" + name), "FAT32", 16_000_000_000L, 9_000_000_000L));
        assertThat(runner.commands).allSatisfy(command -> assertThat(command).doesNotContain(name));
    }

    @ParameterizedTest
    @CsvSource({
        "Internal, <true/>",
        "BusProtocol, <string>SATA</string>",
        "BusProtocol, <string>PCI-Express</string>",
        "BusProtocol, <string>Disk Image</string>",
        "BusProtocol, <string>Thunderbolt</string>",
        "VirtualOrPhysical, <string>Virtual</string>",
        "FilesystemType, <string>apfs</string>",
        "FilesystemType, <string>smbfs</string>",
        "MountPoint, <string>/</string>",
        "MountPoint, <string>/System/Volumes/Data</string>",
        "MountPoint, <string>/Volumes/a/b</string>",
        "MountPoint, <string>/Volumes/..</string>",
        "DeviceIdentifier, <string>disk9s1</string>",
        "Internal, <string>false</string>"
    })
    void leavesOutWhatIsNotSurelyAUsbDrive(String key, String value) throws IOException {
        usbStick("disk4s1", "STICK");
        infos.put("disk4s1", info("disk4s1", "STICK").replaceAll(
                "<key>" + key + "</key>(<string>[^<]*</string>|<true/>|<false/>)", "<key>" + key + "</key>" + value));

        assertThat(service().drives()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Internal", "BusProtocol", "FilesystemType", "MountPoint", "DeviceIdentifier"})
    void leavesOutAVolumeWhenSomethingIsNotSaid(String key) throws IOException {
        usbStick("disk4s1", "STICK");
        infos.put("disk4s1", info("disk4s1", "STICK").replace("<key>" + key + "</key>", "<key>Other</key>"));

        assertThat(service().drives()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Backups.backupdb", "backup_manifest.plist"})
    void leavesOutATimeMachineDiskByWhatIsOnIt(String mark) throws IOException {
        usbStick("disk4s1", "Backup");
        Files.createDirectory(files.getPath("/Volumes/Backup/" + mark));
        usbStick("disk5s1", "STICK");

        assertThat(service().drives()).extracting(Volume::name).containsExactly("STICK");
    }

    @Test
    void leavesOutAPlaceThatTimeMachineNames() throws IOException {
        usbStick("disk4s1", "Backup");
        timeMachine = plist("<key>Destinations</key><array><dict><key>Kind</key><string>Local</string>"
                + "<key>MountPoint</key><string>/Volumes/Backup</string></dict></array>");

        assertThat(service().drives()).isEmpty();
    }

    @Test
    void leavesOutOnlyHfsVolumesWhenTimeMachineCannotBeAsked() throws IOException {
        usbStick("disk4s1", "STICK");
        usbStick("disk5s1", "MAC DISK");
        infos.put("disk5s1", info("disk5s1", "MAC DISK").replace(">msdos<", ">hfs<"));
        timeMachine = new ProgramTimeoutException("tmutil");

        assertThat(service().drives()).extracting(Volume::name).containsExactly("STICK");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<key>Content</key><string>Apple_APFS</string>",
        "<key>Content</key><string>Apple_CoreStorage</string>",
        "<key>Content</key><string>Apple_HFS</string>",
        "<key>Content</key><string>Apple_HFS</string><key>MountPoint</key><string>/Volumes/Backup</string>"
    })
    void leavesOutAWholeDiskThatMayHoldBackups(String sibling) throws IOException {
        Files.createDirectory(files.getPath("/Volumes/Backup"));
        Files.createDirectory(files.getPath("/Volumes/Backup/Backups.backupdb"));
        usbStick("disk4s1", "DATA");
        siblings = "<dict><key>DeviceIdentifier</key><string>disk4s2</string>" + sibling + "</dict>";
        infos.put("disk4s2", info("disk4s2", "Backup").replace(">msdos<", ">hfs<"));
        infos.put("disk5s1", info("disk5s1", "STICK"));
        Files.createDirectory(files.getPath("/Volumes/STICK"));

        assertThat(service().drives()).extracting(Volume::name).containsExactly("STICK");
    }

    @ParameterizedTest
    @ValueSource(strings = {"EFI", "Microsoft Reserved", "Windows Recovery", "Apple_Boot", "0xEF", "0x27"})
    void leavesOutPartitionsThatTheSystemKeepsForItself(String content) throws IOException {
        usbStick("disk4s1", "EFI");
        listed = list().replace("<key>MountPoint</key>", "<key>Content</key><string>" + content
                + "</string><key>MountPoint</key>");

        assertThat(service().drives()).isEmpty();
        assertThat(runner.commands).noneMatch(command -> command.contains("info"));
    }

    @ParameterizedTest
    @CsvSource({
        "FDisk_partition_scheme, DOS_FAT_32, msdos",
        "FDisk_partition_scheme, Windows_FAT_32, msdos",
        "FDisk_partition_scheme, Windows_NTFS, exfat",
        "GUID_partition_scheme, Microsoft Basic Data, msdos",
        "GUID_partition_scheme, Microsoft Basic Data, exfat"
    })
    void findsAStickWithAPartitionTableEvenIfItIsNamedEfi(String scheme, String content, String type)
            throws IOException {
        usbStick("disk4s1", "EFI");
        infos.put("disk4s1", info("disk4s1", "EFI").replace(">msdos<", ">" + type + "<"));
        listed = plist("""
                <key>AllDisksAndPartitions</key><array><dict>
                  <key>Content</key><string>%s</string>
                  <key>DeviceIdentifier</key><string>disk4</string>
                  <key>Partitions</key><array><dict>
                    <key>Content</key><string>%s</string>
                    <key>DeviceIdentifier</key><string>disk4s1</string>
                    <key>MountPoint</key><string>/Volumes/EFI</string>
                  </dict></array>
                </dict></array>
                """.formatted(scheme, content));

        assertThat(service().drives()).extracting(Volume::name).containsExactly("EFI");
    }

    @ParameterizedTest
    @CsvSource({"'', msdos", "'', exfat", "DOS_FAT_32, msdos"})
    void findsAStickWithoutAPartitionTable(String content, String type) throws IOException {
        Files.createDirectory(files.getPath("/Volumes/STICK"));
        infos.put("disk4", info("disk4", "STICK").replace(">msdos<", ">" + type + "<"));
        listed = plist("""
                <key>AllDisksAndPartitions</key><array><dict>
                  <key>Content</key><string>%s</string>
                  <key>DeviceIdentifier</key><string>disk4</string>
                  <key>MountPoint</key><string>/Volumes/STICK</string>
                </dict></array>
                """.formatted(content));

        assertThat(service().drives()).extracting(Volume::name).containsExactly("STICK");
    }

    @Test
    void triesAgainSoonAfterADriveDidNotAnswerAndLessOftenWhileItStaysSo() throws IOException {
        usbStick("disk4s1", "STICK");
        Object answer = infos.put("disk4s1", new ProgramTimeoutException("diskutil"));
        List<List<Volume>> heard = new ArrayList<>();
        List<Integer> asked = new ArrayList<>();

        try (VolumeWatcher watcher = new VolumeWatcher(service(), heard::add)) {
            for (int look = 0; look < 62; look++) {
                long before = infoCalls();
                watcher.look();
                if (infoCalls() > before) {
                    asked.add(look);
                }
            }
            assertThat(asked).containsExactly(0, 1, 3, 7, 15, 30, 45, 60);

            infos.put("disk4s1", answer);
            for (int look = 0; look < 15; look++) {
                watcher.look();
            }
        }
        assertThat(heard).hasSize(2);
        assertThat(heard.getLast()).extracting(Volume::name).containsExactly("STICK");
    }

    @Test
    void findsADriveOnTheNextLookWhenItsSizeCouldNotBeRead() throws IOException {
        usbStick("disk4s1", "STICK");
        AtomicInteger sizes = new AtomicInteger();
        var slow = new MacVolumeService(runner, files, path -> {
            if (sizes.getAndIncrement() == 0) {
                throw new IOException("not ready");
            }
            return space(path);
        });
        List<List<Volume>> heard = new ArrayList<>();

        try (VolumeWatcher watcher = new VolumeWatcher(slow, heard::add)) {
            watcher.look();
            watcher.look();
        }
        assertThat(heard).hasSize(2);
        assertThat(heard.getFirst()).isEmpty();
        assertThat(heard.getLast()).hasSize(1);
    }

    private long infoCalls() {
        return runner.commands.stream().filter(command -> command.contains("info")).count();
    }

    @Test
    void asksOnlyForExternalPhysicalDisksAndOnlyAboutMountedVolumes() throws IOException {
        usbStick("disk4s1", "STICK");

        service().drives();

        assertThat(runner.commands).containsExactly(
                List.of("/usr/sbin/diskutil", "list", "-plist", "external", "physical"),
                List.of("/usr/bin/tmutil", "destinationinfo", "-X"),
                List.of("/usr/sbin/diskutil", "info", "-plist", "disk4s1"));
    }

    @Test
    void isEmptyWithoutADrive() throws IOException {
        assertThat(service().drives()).isEmpty();
        assertThat(service().mounted()).isEmpty();
    }

    @Test
    void leavesOutOnlyTheDriveThatDoesNotAnswer() throws IOException {
        usbStick("disk4s1", "STUCK");
        usbStick("disk5s1", "STICK");
        infos.put("disk4s1", new ProgramTimeoutException("diskutil"));

        assertThat(service().drives()).extracting(Volume::name).containsExactly("STICK");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not a list", "<plist version=\"1.0\"><dict/></plist>"})
    void saysSoWhenTheListCannotBeRead(String output) {
        var broken = new MacVolumeService(new FakeRunner(command -> output), files, this::space);

        assertThatThrownBy(broken::drives).isInstanceOf(IOException.class);
    }

    @Test
    void ejectsTheWholeDisk() throws IOException {
        usbStick("disk4s1", "; rm -rf ~");
        Volume volume = service().drives().getFirst();

        assertThat(service().eject(volume)).isEqualTo(new EjectResult.Done());
        assertThat(runner.commands).last().isEqualTo(List.of("/usr/sbin/diskutil", "eject", "disk4"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Unmount of disk4 failed: at least one volume could not be unmounted",
        "Volume STICK on disk4s1 failed to unmount: dissented by PID 77 (/usr/bin/less)",
        "Couldn't unmount disk: Resource busy"
    })
    void saysThatTheDriveIsInUse(String output) throws IOException {
        usbStick("disk4s1", "STICK");
        eject = FakeRunner.result(1, output);

        assertThat(service().eject(service().drives().getFirst())).isEqualTo(new EjectResult.StillInUse());
    }

    @Test
    void saysThatAnEjectFailed() throws IOException {
        usbStick("disk4s1", "STICK");
        Volume volume = service().drives().getFirst();

        eject = FakeRunner.result(1, "Error -69877");
        assertThat(service().eject(volume)).isInstanceOf(EjectResult.Failed.class);
        eject = new ProgramTimeoutException("diskutil");
        assertThat(service().eject(volume).message()).contains("didn't answer in time");
    }

    @Test
    void ejectsNothingWhenAnotherDriveHasTakenTheSamePlace() throws IOException {
        usbStick("disk4s1", "STICK");
        Volume volume = service().drives().getFirst();
        infos.put("disk4s1", info("disk4s1", "STICK").replace("UUID-disk4s1", "ANOTHER"));

        assertThat(service().eject(volume)).isInstanceOf(EjectResult.Failed.class);
        assertThat(runner.commands).noneMatch(command -> command.contains("eject"));
    }

    private MacVolumeService service() {
        return new MacVolumeService(runner, files, this::space);
    }

    private DiskSpace.Space space(Path path) {
        return new DiskSpace.Space(16_000_000_000L, 9_000_000_000L);
    }

    private void usbStick(String device, String name) throws IOException {
        Files.createDirectory(files.getPath("/Volumes/" + name));
        infos.put(device, info(device, name));
    }

    private Object answer(List<String> command) {
        if (command.get(0).endsWith("tmutil")) {
            return timeMachine;
        }
        return switch (command.get(1)) {
            case "list" -> listed != null ? listed : list();
            case "info" -> infos.get(command.get(3));
            default -> eject;
        };
    }

    /** Each device is a partition of a disk of its own, beside an EFI partition that isn't mounted. */
    private String list() {
        StringBuilder disks = new StringBuilder();
        for (String device : infos.keySet()) {
            if (device.equals("disk4s2")) {
                continue;
            }
            String whole = device.substring(0, device.lastIndexOf('s'));
            disks.append("""
                    <dict>
                      <key>Content</key><string>GUID_partition_scheme</string>
                      <key>DeviceIdentifier</key><string>%s</string>
                      <key>Partitions</key>
                      <array>
                        <dict><key>DeviceIdentifier</key><string>%ss9</string></dict>
                        <dict>
                          <key>DeviceIdentifier</key><string>%s</string>
                          <key>MountPoint</key><string>/Volumes/listed</string>
                        </dict>
                        %s
                      </array>
                      <key>Size</key><integer>16008609792</integer>
                    </dict>
                    """.formatted(whole, whole, device, whole.equals("disk4") ? siblings : ""));
        }
        return plist("<key>AllDisksAndPartitions</key><array>" + disks + "</array>");
    }

    private static String info(String device, String name) {
        String text = name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return plist("""
                <key>BusProtocol</key><string>USB</string>
                <key>DeviceIdentifier</key><string>%s</string>
                <key>FilesystemName</key><string>MS-DOS FAT32</string>
                <key>FilesystemType</key><string>msdos</string>
                <key>Internal</key><false/>
                <key>MountPoint</key><string>/Volumes/%s</string>
                <key>VirtualOrPhysical</key><string>Physical</string>
                <key>VolumeName</key><string>%s</string>
                <key>VolumeUUID</key><string>UUID-%s</string>
                """.formatted(device, text, text, device));
    }

    private static String plist(String entries) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0"><dict>%s</dict></plist>
                """.formatted(entries);
    }
}
