// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Generated designs and awkward folders for tests.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Designs {
    static StitchPlan square(double side, int rgb) {
        List<Command> commands = new ArrayList<>();
        double half = side / 2;
        for (Point corner : List.of(new Point(-half, -half), new Point(half, -half), new Point(half, half),
                new Point(-half, half), new Point(-half, -half))) {
            commands.add(new Command.Stitch(corner));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(rgb, "", "", ""), commands)));
    }

    /** Writes a PES or DST file, by the ending of its name. */
    static Path write(Path file, double side) throws IOException {
        try {
            Files.createDirectories(file.getParent());
            return Files.write(file, DesignFiles.codecFor(file).write(square(side, 0x102030), new WriteOptions("x")));
        } catch (DesignEncodingException e) {
            throw new IOException(e);
        }
    }

    /** Takes away the right to list a folder, or gives it back. */
    static void readable(Path folder, boolean readable) throws IOException {
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            String rights = readable ? "rwx------" : "---------";
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString(rights));
            return;
        }
        AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
        List<AclEntry> entries = new ArrayList<>(view.getAcl());
        if (readable) {
            entries.removeIf(entry -> entry.type() == AclEntryType.DENY);
        } else {
            entries.addFirst(AclEntry.newBuilder().setType(AclEntryType.DENY).setPrincipal(view.getOwner())
                    .setPermissions(AclEntryPermission.LIST_DIRECTORY).build());
        }
        view.setAcl(entries);
    }

    /** A junction on Windows, which needs no rights, and a symbolic link elsewhere. */
    static void link(Path link, Path target) throws IOException, InterruptedException {
        if (System.getProperty("os.name").startsWith("Windows")) {
            new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
        } else {
            Files.createSymbolicLink(link, target);
        }
    }
}
