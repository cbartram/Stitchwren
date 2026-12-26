// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.InvalidPathException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Asks PowerShell. A volume is offered only if it has a drive letter and its disk is connected by USB and holds neither
 * Windows nor what starts it, and its partition isn't one that Windows keeps for itself. The scripts are fixed text.
 * The only thing that goes into one is a drive letter, never a name that someone gave a drive.
 */
final class WindowsVolumeService extends AbstractVolumeService {
    private static final Duration LIST_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration EJECT_TIMEOUT = Duration.ofSeconds(20);
    private static final int FIELDS = 12;
    private static final Set<String> SYSTEM_TYPES = Set.of("System", "Reserved", "Recovery");
    /** Recovery and EFI, as a disk with an MBR numbers them. */
    private static final Set<String> SYSTEM_MBR_TYPES = Set.of("39", "239");

    /** One line for each volume with a letter, with tabs between the fields and the name in base64. */
    static final String LIST_SCRIPT = """
            $ProgressPreference = 'SilentlyContinue'
            $ErrorActionPreference = 'Stop'
            foreach ($p in @(Get-Partition | Where-Object { $_.DriveLetter })) {
                try {
                    $d = Get-Disk -Number $p.DiskNumber
                    $v = $p | Get-Volume
                    $name = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes([string]$v.FileSystemLabel))
                    ($p.DriveLetter, $d.BusType, $d.IsSystem, $d.IsBoot, $v.DriveType, $v.FileSystem, $v.Size,
                        $v.SizeRemaining, $v.UniqueId, $name, $p.Type, $p.MbrType) -join "`t"
                } catch { }
            }
            """;

    /** Declares the three calls of Windows that the eject script needs. It changes nothing. */
    static final String EJECT_TYPES = """
            Add-Type -Namespace Stitchwren -Name Disk -MemberDefinition @'
            [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
            public static extern IntPtr CreateFileW(string name, uint access, uint share, IntPtr security,
                uint creation, uint flags, IntPtr template);
            [DllImport("kernel32.dll", SetLastError = true)]
            public static extern bool DeviceIoControl(IntPtr device, uint code, byte[] input, uint inputSize,
                IntPtr output, uint outputSize, out uint returned, IntPtr overlapped);
            [DllImport("kernel32.dll")]
            public static extern bool CloseHandle(IntPtr handle);
            '@
            """;

    /**
     * Locks the volume, which fails while a file on it is open, then dismounts and ejects it. Prints DONE, BUSY, FAILED
     * or OTHER. OTHER means that nothing was done, because ejecting one volume doesn't make the whole drive safe to
     * pull out: its disk isn't removable media or holds more than one partition. The placeholders are the type
     * declarations and the drive letter.
     */
    private static final String EJECT_SCRIPT = """
            $ProgressPreference = 'SilentlyContinue'
            $ErrorActionPreference = 'Stop'
            %1$s
            $disk = (Get-Partition -DriveLetter '%2$c').DiskNumber
            if (@(Get-Partition -DiskNumber $disk).Count -ne 1 -or
                    (Get-Volume -DriveLetter '%2$c').DriveType -ne 'Removable') { 'OTHER'; exit }
            $handle = [Stitchwren.Disk]::CreateFileW('\\\\.\\%2$c:', [uint32]3221225472, 3, [IntPtr]::Zero, 3, 0,
                [IntPtr]::Zero)
            if ($handle -eq [IntPtr](-1)) { 'FAILED'; exit }
            function Send([uint32]$code, [byte[]]$data) {
                $returned = [uint32]0
                [Stitchwren.Disk]::DeviceIoControl($handle, $code, $data, $(if ($null -ne $data) { $data.Length }
                    else { 0 }),
                    [IntPtr]::Zero, 0, [ref]$returned, [IntPtr]::Zero)
            }
            try {
                $locked = $false
                for ($i = 0; $i -lt 10 -and -not $locked; $i++) {
                    $locked = Send 0x90018 $null
                    if (-not $locked) { Start-Sleep -Milliseconds 300 }
                }
                if (-not $locked) { 'BUSY'; exit }
                if (-not (Send 0x90020 $null)) { 'FAILED'; exit }
                $null = Send 0x2D4804 ([byte[]]@(0))
                if (Send 0x2D4808 $null) { 'DONE' } else { 'FAILED' }
            } finally {
                $null = [Stitchwren.Disk]::CloseHandle($handle)
            }
            """;

    private final ProgramRunner runner;
    private final String powershell;
    private final FileSystem files;

    WindowsVolumeService(ProgramRunner runner, String systemRoot, FileSystem files) {
        this.runner = runner;
        this.powershell = systemRoot + "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe";
        this.files = files;
    }

    @Override
    public List<Volume> drives() throws IOException {
        ProgramRunner.Result result = run(LIST_SCRIPT, LIST_TIMEOUT);
        if (result.exitCode() != 0) {
            throw new IOException("PowerShell couldn't list the drives, exit code " + result.exitCode());
        }
        List<Volume> drives = new ArrayList<>();
        result.outputText().lines().forEach(line -> volume(line).ifPresent(drives::add));
        return drives;
    }

    @Override
    public Set<String> mounted() {
        return StreamSupport.stream(files.getRootDirectories().spliterator(), false)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }

    @Override
    EjectResult ejectListed(Volume volume) throws IOException {
        char letter = volume.path().toString().charAt(0);
        if (letter < 'A' || letter > 'Z') {
            return new EjectResult.Failed("Stitchwren doesn't know this drive.");
        }
        ProgramRunner.Result result = run(ejectScript(letter), EJECT_TIMEOUT);
        return switch (result.exitCode() == 0 ? result.outputText().strip() : "") {
            case "DONE" -> new EjectResult.Done();
            case "BUSY" -> new EjectResult.StillInUse();
            case "OTHER" -> new EjectResult.Failed("Stitchwren can't safely eject this kind of drive. "
                    + "Use Safely Remove Hardware in the taskbar.");
            default -> new EjectResult.Failed("Windows couldn't eject the drive. Use Safely Remove Hardware in the "
                    + "taskbar.");
        };
    }

    static String ejectScript(char letter) {
        return EJECT_SCRIPT.formatted(EJECT_TYPES, letter);
    }

    private ProgramRunner.Result run(String script, Duration timeout) throws IOException {
        // Encoded, so that no quoting rule of a command line applies to the script.
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        return runner.run(List.of(powershell, "-NoLogo", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded),
                timeout);
    }

    /** The volume of one line of the list, or nothing if it isn't surely a USB drive. */
    private Optional<Volume> volume(String line) {
        String[] field = line.split("\t", -1);
        if (field.length != FIELDS
                || !field[0].matches("[A-Z]")
                || !"USB".equals(field[1])
                || !"False".equals(field[2])
                || !"False".equals(field[3])
                || !("Removable".equals(field[4]) || "Fixed".equals(field[4]))
                || field[5].isEmpty()
                || SYSTEM_TYPES.contains(field[10])
                || SYSTEM_MBR_TYPES.contains(field[11])) {
            return Optional.empty();
        }
        try {
            long size = Long.parseLong(field[6]);
            long free = Long.parseLong(field[7]);
            if (size <= 0) {
                return Optional.empty();
            }
            String name = new String(Base64.getDecoder().decode(field[9]), StandardCharsets.UTF_8);
            return Optional.of(new Volume(field[0] + " " + field[8], name, files.getPath(field[0] + ":\\"), field[5],
                    size, free));
        } catch (IllegalArgumentException e) {
            // Also a number or a path that can't be read.
            return Optional.empty();
        }
    }
}
