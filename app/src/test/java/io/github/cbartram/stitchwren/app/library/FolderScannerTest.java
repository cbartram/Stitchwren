// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.github.cbartram.stitchwren.files.DesignFiles;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FolderScannerTest {
    @TempDir
    Path temporary;

    private final List<String> found = new ArrayList<>();

    private Optional<String> scan(Path folder) {
        found.clear();
        List<FolderProblem> problems = FolderScanner.scan(List.of(folder),
                design -> found.add(folder.relativize(design.file()).toString().replace('\\', '/')), () -> false);
        found.sort(null);
        return problems.stream().map(FolderProblem::message).findFirst();
    }

    @Test
    void findsDesignsInSubfoldersWhateverTheCaseOfTheEnding() throws IOException {
        Designs.write(temporary.resolve("a.pes"), 10);
        Designs.write(temporary.resolve("sub/deeper/rose_4x4 (1).PES"), 10);
        Designs.write(temporary.resolve("sub/b.Dst"), 10);
        Files.writeString(temporary.resolve("readme.txt"), "no");
        Files.writeString(temporary.resolve("pes"), "no ending");
        Files.writeString(temporary.resolve("sub/._b.dst"), "from a Mac");

        assertEquals(Optional.empty(), scan(temporary));
        assertEquals(List.of("a.pes", "sub/b.Dst", "sub/deeper/rose_4x4 (1).PES"), found);
    }

    @Test
    void aFolderThatContainsItselfIsListedOnce() throws IOException, InterruptedException {
        Path root = Files.createDirectory(temporary.resolve("root"));
        Designs.write(root.resolve("sub/a.pes"), 10);
        Designs.write(temporary.resolve("outside/b.pes"), 10);
        Designs.link(root.resolve("sub/back"), root);
        Designs.link(root.resolve("sub/again"), root.resolve("sub"));
        Designs.link(root.resolve("elsewhere"), temporary.resolve("outside"));
        Designs.link(temporary.resolve("outside/loop"), root);

        assertEquals(Optional.empty(), scan(root));
        assertEquals(List.of("elsewhere/b.pes", "sub/a.pes"), found);
    }

    @Test
    void aFolderThatIsGoneSaysSo() {
        assertTrue(scan(temporary.resolve("unplugged")).orElseThrow().contains("isn't there"));
        assertEquals(List.of(), found);
    }

    @Test
    void aSubfolderWithoutPermissionDoesNotStopTheScan() throws IOException {
        Designs.write(temporary.resolve("open/a.pes"), 10);
        Designs.write(temporary.resolve("closed/b.pes"), 10);
        Path closed = temporary.resolve("closed");
        Designs.readable(closed, false);
        try {
            assumeFalse(canList(closed), "this user can read everything");
            assertEquals(Optional.of("The folder closed inside it can't be read."), scan(temporary));
            assertEquals(List.of("open/a.pes"), found);
            assertEquals(Optional.of("The computer doesn't allow reading this folder."), scan(closed));
        } finally {
            Designs.readable(closed, true);
        }
    }

    private List<String> scanAll(Path... roots) {
        List<String> names = new ArrayList<>();
        assertEquals(List.of(), FolderScanner.scan(List.of(roots), design -> names.add(design.name()), () -> false));
        names.sort(null);
        return names;
    }

    @Test
    void foldersThatContainEachOtherShowNothingTwice() throws IOException, InterruptedException {
        Path first = temporary.resolve("first");
        Path second = temporary.resolve("second");
        Designs.write(first.resolve("a.pes"), 10);
        Designs.write(second.resolve("b.pes"), 10);
        Designs.link(first.resolve("to second"), second);
        Designs.link(second.resolve("to first"), first);

        assertEquals(List.of("a.pes", "b.pes"), scanAll(first, second));
        assertEquals(List.of("a.pes", "b.pes"), scanAll(second, first));
    }

    @Test
    void aFolderAndItsSubfolderOrTheSameFolderTwiceShowNothingTwice() throws IOException, InterruptedException {
        Path folder = temporary.resolve("designs");
        Designs.write(folder.resolve("a.pes"), 10);
        Designs.write(folder.resolve("sub/b.pes"), 10);
        Path other = temporary.resolve("other name");
        Designs.link(other, folder);
        Path capitals = temporary.resolve("DESIGNS");

        assertEquals(List.of("a.pes", "b.pes"), scanAll(folder, folder.resolve("sub")));
        assertEquals(List.of("a.pes", "b.pes"), scanAll(folder.resolve("sub"), folder));
        assertEquals(List.of("a.pes", "b.pes"), scanAll(folder, other));
        if (Files.isDirectory(capitals)) {
            assertEquals(List.of("a.pes", "b.pes"), scanAll(folder, capitals));
        }
    }

    @Test
    void findsAndDrawsADesignAtAPathLongerThan260Characters() throws IOException {
        Path deep = temporary;
        while (deep.toString().length() < 300) {
            deep = deep.resolve("a folder with a rather long name");
        }
        Path file = Designs.write(deep.resolve("design.pes"), 10);
        List<DesignFile> designs = new ArrayList<>();

        assertEquals(List.of(), FolderScanner.scan(List.of(temporary), designs::add, () -> false));

        assertTrue(designs.getFirst().file().toString().length() > 260);
        assertEquals(designs.getFirst().file(), file);
        assertInstanceOf(Thumbnail.Picture.class, new Thumbnailer(DesignFiles::read).draw(file, 40));
    }

    @Test
    void stopsWhenAsked() throws IOException {
        for (int i = 0; i < 20; i++) {
            Designs.write(temporary.resolve(i + ".pes"), 10);
        }
        List<DesignFile> some = new ArrayList<>();

        FolderScanner.scan(List.of(temporary), some::add, () -> some.size() >= 3);

        assertEquals(3, some.size());
    }

    private static boolean canList(Path folder) {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            entries.iterator().hasNext();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
