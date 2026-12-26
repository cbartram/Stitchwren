// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The lines of internal disks have the form that the list script printed on a Windows 11 PC, with made up ids. The
 * lines of USB drives are written by hand, because no USB drive was plugged in.
 */
class WindowsVolumeServiceTest {
    private static final String INTERNAL = line("E", "NVMe", "False", "False", "Fixed", "NTFS", "M.2 Games")
            + line("C", "NVMe", "True", "True", "Fixed", "NTFS", "");

    private Object list = INTERNAL;
    private Object eject = "DONE\r\n";
    private final FakeRunner runner = new FakeRunner(command -> script(command).equals(WindowsVolumeService.LIST_SCRIPT)
            ? list : eject);
    private final WindowsVolumeService service =
            new WindowsVolumeService(runner, "C:\\Windows", FileSystems.getDefault());

    @Test
    void leavesOutInternalDisks() throws IOException {
        assertThat(service.drives()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MY STICK", "Mom's \"best\"", "Bögen é à", "; rm -rf ~", "a\tb", ""})
    void readsAnyNameAsItIs(String name) throws IOException {
        list = INTERNAL + line("F", "USB", "False", "False", "Removable", "FAT32", name);

        assertThat(service.drives()).containsExactly(new Volume("F \\\\?\\Volume{F}\\", name, Path.of("F:\\"), "FAT32",
                16_000_000_000L, 9_000_000_000L));
    }

    @ParameterizedTest
    @CsvSource({
        "F, SATA, False, False, Fixed, NTFS",
        "F, File Backed Virtual, False, False, Fixed, NTFS",
        "F, iSCSI, False, False, Fixed, NTFS",
        "F, USB, True, False, Fixed, NTFS",
        "F, USB, False, True, Fixed, NTFS",
        "F, USB, '', False, Fixed, NTFS",
        "F, USB, False, False, CD-ROM, UDF",
        "F, USB, False, False, Network, NTFS",
        "F, USB, False, False, Removable, ''",
        "FG, USB, False, False, Removable, FAT32"
    })
    void leavesOutWhatIsNotSurelyAUsbDrive(String letter, String bus, String system, String boot, String type,
            String fileSystem) throws IOException {
        list = line(letter, bus, system, boot, type, fileSystem, "X");

        assertThat(service.drives()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"System, ''", "Reserved, ''", "Recovery, ''", "Unknown, 39", "Unknown, 239"})
    void leavesOutPartitionsThatWindowsKeepsForItself(String type, String mbrType) throws IOException {
        list = line("F", "USB", "False", "False", "Removable", "FAT32", "STICK")
                .replace("Basic\t\r\n", type + "\t" + mbrType + "\r\n");

        assertThat(service.drives()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"Basic, ''", "FAT32, 12", "IFS, 7", "Unknown, ''"})
    void findsAStickWhatEverItsNameWithAnyPartitionForFiles(String type, String mbrType) throws IOException {
        list = line("F", "USB", "False", "False", "Removable", "FAT32", "EFI")
                .replace("Basic\t\r\n", type + "\t" + mbrType + "\r\n");

        assertThat(service.drives()).extracting(Volume::name).containsExactly("EFI");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "WARNING: something",
        "F\tUSB\tFalse\tFalse\tRemovable\tFAT32\t\t\tid\t\tBasic\t",
        "F\tUSB\tFalse\tFalse\tRemovable\tFAT32\t0\t0\tid\t\tBasic\t",
        "F\tUSB\tFalse\tFalse\tRemovable\tFAT32\t5\t5\tid\t!!\tBasic\t"
    })
    void isEmptyForLinesThatDoNotSayEnough(String output) throws IOException {
        list = output;

        assertThat(service.drives()).isEmpty();
    }

    @Test
    void saysSoWhenPowerShellFails() {
        list = FakeRunner.result(1, "");

        assertThatThrownBy(service::drives).isInstanceOf(IOException.class);
    }

    @Test
    void startsPowerShellWithOneFixedScript() throws IOException {
        service.drives();

        List<String> command = runner.commands.getFirst();
        assertThat(command.getFirst()).isEqualTo("C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe");
        assertThat(command).contains("-NoProfile", "-NonInteractive", "-EncodedCommand");
        assertThat(script(command)).isEqualTo(WindowsVolumeService.LIST_SCRIPT);
    }

    @ParameterizedTest
    @CsvSource({"DONE, Done", "BUSY, StillInUse", "FAILED, Failed", "OTHER, Failed", "'', Failed", "garbage, Failed"})
    void reportsHowAnEjectEnded(String output, String result) throws IOException {
        Volume volume = plugIn("; Remove-Item C:\\ -Recurse");
        eject = output + "\r\n";

        assertThat(service.eject(volume).getClass().getSimpleName()).isEqualTo(result);
    }

    @Test
    void putsOnlyTheLetterIntoTheEjectScript() throws IOException {
        Volume volume = plugIn("'@; Stop-Computer");

        service.eject(volume);

        assertThat(script(runner.commands.getLast()))
                .isEqualTo(WindowsVolumeService.ejectScript('F'))
                .contains("'\\\\.\\F:'")
                .doesNotContain("Stop-Computer");
    }

    @Test
    void doesNotCallAnEjectDoneWhenPowerShellFailsOrHangs() throws IOException {
        Volume volume = plugIn("STICK");

        eject = FakeRunner.result(1, "DONE");
        assertThat(service.eject(volume)).isInstanceOf(EjectResult.Failed.class);
        eject = new ProgramTimeoutException("powershell");
        assertThat(service.eject(volume).message()).contains("didn't answer in time");
    }

    @Test
    void ejectsNothingWhenTheDriveIsGone() throws IOException {
        Volume volume = plugIn("STICK");
        list = INTERNAL;

        assertThat(service.eject(volume)).isInstanceOf(EjectResult.Failed.class);
        assertThat(runner.commands).hasSize(2);
    }

    private Volume plugIn(String name) throws IOException {
        list = line("F", "USB", "False", "False", "Removable", "FAT32", name);
        return service.drives().getFirst();
    }

    private static String line(String letter, String bus, String system, String boot, String type, String fileSystem,
            String name) {
        String encoded = Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.UTF_8));
        return String.join("\t", letter, bus, system, boot, type, fileSystem, "16000000000", "9000000000",
                "\\\\?\\Volume{" + letter + "}\\", encoded, "Basic", "") + "\r\n";
    }

    private static String script(List<String> command) {
        return new String(Base64.getDecoder().decode(command.getLast()), StandardCharsets.UTF_16LE);
    }
}
