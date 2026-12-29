// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class SaveTest {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);
    private static final byte[] APPLE_DOUBLE = {0x00, 0x05, 0x16, 0x07, 0x00, 0x02};
    private static final byte[] OLD = {1, 2, 3};

    @TempDir
    private Path drive;

    @Test
    void savesWhatWasCheckedAndReadsItBack() throws Exception {
        Prepared prepared = prepare(square(0), new PesCodec());

        SaveResult result = prepared.save(Disk.system(), drive, false);

        assertThat(result).isEqualTo(new SaveResult.Saved(drive.resolve("rose.pes"), List.of()));
        assertThat(Files.readAllBytes(drive.resolve("rose.pes")))
                .isEqualTo(new PesCodec().write(square(0), new WriteOptions("rose")));
        assertThat(names()).containsExactly("rose.pes");
    }

    @ParameterizedTest
    @CsvSource({
        "LIST, FULL", "LIST, PULLED", "LIST, DENIED",
        "CREATE, FULL", "CREATE, PULLED", "CREATE, DENIED",
        "WRITE, FULL", "WRITE, PULLED", "WRITE, DENIED",
        "FLUSH, FULL", "FLUSH, PULLED", "FLUSH, DENIED",
        "READ_TEMPORARY, PULLED", "READ_TEMPORARY, DENIED",
        "RENAME, FULL", "RENAME, PULLED", "RENAME, DENIED",
    })
    void aFailureLeavesNoFileUnderTheNameAndKeepsTheOldOne(FaultyDisk.Step step, FaultyDisk.Trouble trouble)
            throws Exception {
        Files.write(drive.resolve("rose.pes"), OLD);
        FaultyDisk disk = new FaultyDisk(step, trouble);

        SaveResult result = prepare(square(0), new PesCodec()).save(disk, drive, true);

        assertThat(Files.readAllBytes(drive.resolve("rose.pes"))).isEqualTo(OLD);
        if (step == FaultyDisk.Step.RENAME && trouble == FaultyDisk.Trouble.PULLED) {
            // Nothing can be looked at anymore, so nobody knows whether it was saved.
            assertThat(((SaveResult.Unconfirmed) result).message()).contains("can't tell", "Don't sew");
            return;
        }
        assertThat(result).isInstanceOf(SaveResult.Failed.class);
        // A drive that was pulled out keeps the unfinished file, and the message has to say so.
        List<String> unfinished = names().stream().filter(name -> name.endsWith(".tmp")).toList();
        String message = ((SaveResult.Failed) result).message();
        if (step == FaultyDisk.Step.LIST) {
            assertThat(message).startsWith("Nothing was saved.");
        } else if (unfinished.isEmpty()) {
            assertThat(message).contains("rose.pes");
        } else {
            assertThat(trouble).isEqualTo(FaultyDisk.Trouble.PULLED);
            assertThat(message).contains(unfinished).contains("may");
        }
    }

    @ParameterizedTest
    @CsvSource({
        "FULL, There isn't enough room",
        "PULLED, pulled out",
        "DENIED, didn't allow writing",
    })
    void theMessageSaysWhatWentWrong(FaultyDisk.Trouble trouble, String words) throws Exception {
        SaveResult result = prepare(square(0), new PesCodec())
                .save(new FaultyDisk(FaultyDisk.Step.WRITE, trouble), drive, false);

        assertThat(((SaveResult.Failed) result).message()).contains(words);
    }

    @Test
    void saysSoWhenAnUnfinishedFileCantBeRemoved() throws Exception {
        FaultyDisk disk = new FaultyDisk(FaultyDisk.Step.DELETE, FaultyDisk.Trouble.DENIED);
        disk.damagesTemporary = true;

        SaveResult result = prepare(square(0), new PesCodec()).save(disk, drive, false);

        assertThat(names()).singleElement().asString().endsWith(".tmp");
        assertThat(((SaveResult.Failed) result).message()).contains(names().getFirst())
                .contains("safe to delete");
    }

    @Test
    void neverRenamesAFileThatReadsBackWrong() throws Exception {
        Files.write(drive.resolve("rose.pes"), OLD);
        FaultyDisk disk = FaultyDisk.working();
        disk.damagesTemporary = true;

        SaveResult result = prepare(square(0), new PesCodec()).save(disk, drive, true);

        assertThat(((SaveResult.Failed) result).message()).contains("rose.pes was not saved");
        assertThat(Files.readAllBytes(drive.resolve("rose.pes"))).isEqualTo(OLD);
        assertThat(names()).containsExactly("rose.pes");
    }

    @Test
    void deletesAFileThatReadsBackWrongUnderItsFinalName() throws Exception {
        FaultyDisk disk = FaultyDisk.working();
        disk.damagesSaved = true;

        SaveResult result = prepare(square(0), new PesCodec()).save(disk, drive, false);

        // A byte that differs may be somebody else's, so the file is kept under a name that no machine shows.
        assertThat(((SaveResult.Unconfirmed) result).message()).contains("now called rose.pes.unchecked");
        assertThat(names()).containsExactly("rose.pes.unchecked");
    }

    @ParameterizedTest
    @EnumSource(value = FaultyDisk.Trouble.class, names = {"PULLED", "DENIED"})
    void isNotSavedWhenItCantBeReadBack(FaultyDisk.Trouble trouble) throws Exception {
        SaveResult result = prepare(square(0), new PesCodec())
                .save(new FaultyDisk(FaultyDisk.Step.READ_SAVED, trouble), drive, false);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("couldn't be read back")
                .contains("Don't sew");
    }

    @Test
    void saysWhenTheOldFileIsGoneAndTheNewOneDidntArrive() throws Exception {
        Files.write(drive.resolve("rose.pes"), OLD);
        FaultyDisk disk = FaultyDisk.working();
        disk.losesTargetOnRename = true;

        SaveResult result = prepare(square(0), new PesCodec()).save(disk, drive, true);

        assertThat(names()).containsExactly("rose.pes.before");
        assertThat(((SaveResult.Unconfirmed) result).message())
                .contains("There is no file called rose.pes there now", "rose.pes.before", "Don't sew");
        assertThat(Files.readAllBytes(drive.resolve("rose.pes.before"))).isEqualTo(OLD);
    }

    @Test
    void neverDeletesAFileThatAlreadyHadTheTemporaryName() throws Exception {
        Disk taken = new FaultyDisk(FaultyDisk.Step.CREATE, FaultyDisk.Trouble.DENIED) {
            @Override
            public void delete(Path file) {
                throw new AssertionError("Deleted " + file);
            }
        };

        assertThat(prepare(square(0), new PesCodec()).save(taken, drive, false)).isInstanceOf(SaveResult.Failed.class);
    }

    @Test
    void movesAsideWhatAFailedRenameLeftUnderTheName() throws Exception {
        Files.write(drive.resolve("rose.pes"), OLD);
        FaultyDisk disk = FaultyDisk.working();
        disk.damagesTargetOnRename = true;

        SaveResult result = prepare(square(0), new PesCodec()).save(disk, drive, true);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("rose.pes.unchecked", "rose.pes.before");
        assertThat(names()).containsExactlyInAnyOrder("rose.pes.unchecked", "rose.pes.before");
    }

    @Test
    void theCommandLineKeepsTheNameItWasGiven() throws Exception {
        // As on a drive that tells upper and lower case apart, where the list holds another spelling.
        Disk listing = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            @Override
            public List<String> list(Path folder) {
                return List.of("OUT.PES");
            }
        };

        SaveResult result = SafeWrite.toExactly(listing, drive, "out.pes", OLD, SafeWrite.Agreement.ANY);

        assertThat(result).isEqualTo(new SaveResult.Saved(drive.resolve("out.pes"), List.of()));
        assertThat(names()).containsExactly("out.pes");
    }

    @Test
    void aLinkToAFolderIsAFolder() throws Exception {
        Path real = Files.createDirectory(drive.resolve("real"));
        Path link = link(drive.resolve("link"), real);

        SaveResult result = prepare(square(0), new PesCodec())
                .save(new FaultyDisk(FaultyDisk.Step.WRITE, FaultyDisk.Trouble.FULL), link, false);

        assertThat(((SaveResult.Failed) result).message()).contains("isn't enough room")
                .contains("No unfinished file was left behind");
        assertThat(Disk.system().isFolder(link)).isTrue();
    }

    /** A symbolic link, or on a Windows that doesn't allow one, a junction. */
    private static Path link(Path link, Path target) throws Exception {
        try {
            return Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
            new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
            Assumptions.assumeTrue(Files.exists(link));
            return link;
        }
    }

    @Test
    void noticesADstFileThatLostItsTrims() throws Exception {
        ThreadColor thread = new ThreadColor(0, "", "", "");
        StitchPlan cut = new StitchPlan(List.of(new StitchBlock(thread,
                List.of(stitch(0, 0), stitch(5, 0), new Command.Trim(), stitch(6, 0), new Command.Trim()))));
        StitchPlan uncut = new StitchPlan(List.of(new StitchBlock(thread,
                List.of(stitch(0, 0), stitch(5, 0), stitch(6, 0)))));
        StitchPlan moved = new StitchPlan(List.of(new StitchBlock(thread,
                List.of(stitch(0, 0), new Command.Trim(), stitch(5, 0), stitch(6, 0), new Command.Trim()))));
        DstCodec codec = new DstCodec();
        StitchPlan copy = codec.read(java.nio.ByteBuffer.wrap(codec.write(cut, new WriteOptions("x")))).plan();

        assertThat(DesignFiles.sameDesign(codec, cut, copy)).isTrue();
        assertThat(DesignFiles.sameDesign(codec, uncut, copy)).isFalse();
        assertThat(DesignFiles.sameDesign(codec, moved, copy)).isFalse();
        StitchPlan lost = codec.read(java.nio.ByteBuffer.wrap(codec.write(uncut, new WriteOptions("x")))).plan();
        assertThat(DesignFiles.sameDesign(codec, cut, lost)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"pes, 2", "pes, 8", "pes, 10", "dst, +X", "dst, -X", "dst, +Y", "dst, -Y", "dst, ST", "dst, CO"})
    void noticesAHeaderThatDisagreesWithThePlan(String type, String field) throws Exception {
        DesignCodec codec = type.equals("pes") ? new PesCodec() : new DstCodec();
        byte[] file = codec.write(square(-2), new WriteOptions("rose"));
        assertThat(DesignFiles.sameHeader(codec, square(-2), file)).isTrue();

        int at = type.equals("pes")
                ? java.nio.ByteBuffer.wrap(file).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(8) + 512
                        + Integer.parseInt(field)
                // The last digit, which is as far along as the field is wide.
                : new String(file, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf("\r" + field + ":")
                        + field.length() + 1 + Map.of("ST", 7, "CO", 3).getOrDefault(field, 5);
        file[at]++;

        assertThat(DesignFiles.sameHeader(codec, square(-2), file)).isFalse();
    }

    @Test
    void aFolderThatCantBeFlushedDoesntMatter() throws Exception {
        SaveResult result = prepare(square(0), new PesCodec())
                .save(new FaultyDisk(FaultyDisk.Step.FLUSH_FOLDER, FaultyDisk.Trouble.DENIED), drive, false);

        assertThat(result).isInstanceOf(SaveResult.Saved.class);
    }

    @Test
    void aFolderThatIsNotThereIsNeverMade() throws Exception {
        Path gone = drive.resolve("UNPLUGGED");

        SaveResult result = prepare(square(0), new PesCodec()).save(Disk.system(), gone, false);

        assertThat(((SaveResult.Failed) result).message()).startsWith("Nothing was saved.").contains("pulled out");
        assertThat(gone).doesNotExist();
    }

    @Test
    void asksBeforeItReplacesAFileInAnyCase() throws Exception {
        Files.write(drive.resolve("ROSE.PES"), OLD);
        Prepared prepared = prepare(square(0), new PesCodec());

        SaveResult refused = prepared.save(Disk.system(), drive, false);

        assertThat(refused).isEqualTo(new SaveResult.Exists(drive.resolve("ROSE.PES")));
        assertThat(Files.readAllBytes(drive.resolve("ROSE.PES"))).isEqualTo(OLD);
        assertThat(names()).containsExactly("ROSE.PES");

        SaveResult replaced = prepared.save(Disk.system(), drive, true);

        assertThat(replaced).isInstanceOf(SaveResult.Saved.class);
        assertThat(names()).containsExactly("ROSE.PES");
        assertThat(Files.size(drive.resolve("ROSE.PES"))).isGreaterThan(OLD.length);
    }

    @Test
    void asksWhenAFileAppearsWhileSaving() throws Exception {
        // The second look at the folder is the one right before the rename.
        Disk appearing = new FaultyDiskThatGainsAFile(drive.resolve("rose.pes"));

        SaveResult result = prepare(square(0), new PesCodec()).save(appearing, drive, false);

        assertThat(result).isEqualTo(new SaveResult.Exists(drive.resolve("rose.pes")));
        assertThat(Files.readAllBytes(drive.resolve("rose.pes"))).isEqualTo(OLD);
        assertThat(names()).containsExactly("rose.pes");
    }

    @Test
    void neverReplacesAFolder() throws Exception {
        Files.createDirectory(drive.resolve("rose.pes"));

        SaveResult result = prepare(square(0), new PesCodec()).save(Disk.system(), drive, true);

        assertThat(((SaveResult.Failed) result).message()).contains("isn't a normal file");
        assertThat(drive.resolve("rose.pes")).isDirectory();
    }

    @Test
    void deletesOnlyTheCompanionOfTheFileItWrote() throws Exception {
        Files.write(drive.resolve("._rose.pes"), APPLE_DOUBLE);
        Files.write(drive.resolve("._other.pes"), APPLE_DOUBLE);
        Files.write(drive.resolve("other.pes"), OLD);
        Files.write(drive.resolve("._notes"), APPLE_DOUBLE);

        prepare(square(0), new PesCodec()).save(Disk.system(), drive, false);

        assertThat(names()).containsExactlyInAnyOrder("rose.pes", "other.pes", "._other.pes", "._notes");
    }

    @Test
    void keepsAFileNamedLikeACompanionThatHoldsSomethingElse() throws Exception {
        byte[][] others = {{}, {0x00, 0x05, 0x16}, {0x00, 0x05, 0x16, 0x00, 1}, "letters".getBytes()};
        for (byte[] content : others) {
            Files.write(drive.resolve("._rose.pes"), content);

            SaveResult result = prepare(square(0), new PesCodec()).save(Disk.system(), drive, true);

            assertThat(result).isInstanceOf(SaveResult.Saved.class);
            assertThat(Files.readAllBytes(drive.resolve("._rose.pes"))).isEqualTo(content);
        }
    }

    @Test
    void keepsAFolderNamedLikeACompanion() throws Exception {
        Files.createDirectory(drive.resolve("._rose.pes"));

        SaveResult result = prepare(square(0), new PesCodec()).save(Disk.system(), drive, false);

        assertThat(result).isInstanceOf(SaveResult.Saved.class);
        assertThat(drive.resolve("._rose.pes")).isDirectory();
    }

    @Test
    void keepsTheCompanionWhenNothingWasSaved() throws Exception {
        Files.write(drive.resolve("rose.pes"), OLD);
        Files.write(drive.resolve("._rose.pes"), APPLE_DOUBLE);

        prepare(square(0), new PesCodec())
                .save(new FaultyDisk(FaultyDisk.Step.WRITE, FaultyDisk.Trouble.FULL), drive, true);

        assertThat(names()).containsExactlyInAnyOrder("rose.pes", "._rose.pes");
    }

    @Test
    void saysSoWhenACompanionCantBeRemoved() throws Exception {
        Files.write(drive.resolve("._rose.pes"), APPLE_DOUBLE);

        SaveResult result = prepare(square(0), new PesCodec())
                .save(new FaultyDisk(FaultyDisk.Step.DELETE, FaultyDisk.Trouble.DENIED), drive, false);

        assertThat(((SaveResult.Saved) result).notes()).singleElement().asString().contains("._rose.pes");
    }

    @Test
    void leavesEveryOtherFileOnTheDriveAsItWas() throws Exception {
        Map<String, byte[]> others = new HashMap<>();
        for (String name : List.of("flower.pes", "stitchwren-0.tmp", ".Trashes-note", "._flower.pes")) {
            others.put(name, name.startsWith("._") ? APPLE_DOUBLE : OLD);
            Files.write(drive.resolve(name), others.get(name));
        }

        prepare(square(0), new PesCodec()).save(Disk.system(), drive, false);

        for (var other : others.entrySet()) {
            assertThat(Files.readAllBytes(drive.resolve(other.getKey()))).isEqualTo(other.getValue());
        }
    }

    @Test
    void aDesignWithAnErrorHasNoBytesToSave() throws Exception {
        Prepared prepared = prepare(square(80), new PesCodec());

        assertThat(prepared.canBeSaved()).isFalse();
        assertThatThrownBy(() -> prepared.save(Disk.system(), drive, true)).isInstanceOf(IllegalStateException.class);
        assertThat(names()).isEmpty();
    }

    @Test
    void refusesAnUnsafeName() {
        for (String name : List.of("my rose!", "../rose", "CON", "a".repeat(65), "")) {
            assertThatThrownBy(() -> DesignFiles.prepare(square(0), new PesCodec(), name, MACHINE,
                    LengthText.MILLIMETERS)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void readsBackDstWithLongMovesAndTrims() throws Exception {
        ThreadColor thread = new ThreadColor(0x123456, "", "", "");
        List<Command> first = List.of(new Command.Jump(new Point(-40, -40)), stitch(-40, -40), stitch(-10, -40),
                new Command.Trim(), new Command.Jump(new Point(40, 40)), stitch(40, 40), stitch(40, 41));
        List<Command> second = List.of(stitch(-45, 45), stitch(-44, 45), new Command.Trim());
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(thread, first), new StitchBlock(thread, second)));

        assertThat(prepare(plan, new DstCodec()).canBeSaved()).isTrue();
        assertThat(prepare(plan, new PesCodec()).canBeSaved()).isTrue();
    }

    @Test
    void warnsOfTheCutsThatADstFileAddsAndStillSaves() throws Exception {
        ThreadColor thread = new ThreadColor(0, "", "", "");
        // A jump of 30 mm, then three short jumps, then a long move that the plan trims anyway.
        List<Command> commands = List.of(stitch(-30, 0), new Command.Jump(new Point(0, 0)), stitch(1, 0),
                new Command.Jump(new Point(2, 0)), new Command.Jump(new Point(3, 0)),
                new Command.Jump(new Point(4, 0)), stitch(5, 0), new Command.Trim(),
                new Command.Jump(new Point(40, 0)), stitch(40, 0), new Command.Jump(new Point(20, 0)), stitch(20, 0));
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(thread, commands)));

        Prepared dst = prepare(plan, new DstCodec());

        assertThat(dst.canBeSaved()).isTrue();
        assertThat(dst.findings()).filteredOn(finding -> finding.code().equals("DST_CUTS")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("2 extra times"));
        assertThat(prepare(plan, new PesCodec()).findings()).extracting(Finding::code).doesNotContain("DST_CUTS");
        assertThat(prepare(square(0), new DstCodec()).findings()).extracting(Finding::code)
                .doesNotContain("DST_CUTS");
    }

    @Test
    void saysThatAFolderDoesntExist() throws Exception {
        Path missing = drive.resolve("nowhere");

        assertThatThrownBy(() -> DesignFiles.write(missing.resolve("rose.pes"), square(0), new PesCodec(), "rose",
                MACHINE)).hasMessageContaining("doesn't exist").message().doesNotContain("pulled out");
    }

    @Test
    void noticesADesignThatReadsBackDifferently() throws Exception {
        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            StitchPlan copy = codec.read(java.nio.ByteBuffer.wrap(
                    codec.write(square(0), new WriteOptions("rose")))).plan();

            assertThat(DesignFiles.sameDesign(codec, square(0), copy)).isTrue();
            assertThat(DesignFiles.sameDesign(codec, square(1), copy)).isFalse();
        }
    }

    private static Prepared prepare(StitchPlan plan, DesignCodec codec) throws IOException {
        return DesignFiles.prepare(plan, codec, "rose", MACHINE, LengthText.MILLIMETERS);
    }

    private static Command stitch(double x, double y) {
        return new Command.Stitch(new Point(x, y));
    }

    private static StitchPlan square(double left) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(left, 0)));
        for (int i = 0; i < 40; i++) {
            commands.add(stitch(left + i % 2 * 5, i * 0.5));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0xCC0000, "Red", "", ""), commands)));
    }

    private List<String> names() {
        try (Stream<Path> files = Files.list(drive)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Someone else puts a file with the wanted name there while the temporary file is written. */
    private static final class FaultyDiskThatGainsAFile implements Disk {
        private final Disk disk = FaultyDisk.working();
        private final Path file;

        private FaultyDiskThatGainsAFile(Path file) {
            this.file = file;
        }

        @Override
        public void flush(Path written) throws IOException {
            Files.write(file, OLD);
        }

        @Override
        public Kind kind(Path path) throws IOException {
            return disk.kind(path);
        }

        @Override
        public boolean isFolder(Path path) throws IOException {
            return disk.isFolder(path);
        }

        @Override
        public List<String> list(Path folder) throws IOException {
            return disk.list(folder);
        }

        @Override
        public void create(Path path) throws IOException {
            disk.create(path);
        }

        @Override
        public void write(Path path, byte[] content) throws IOException {
            disk.write(path, content);
        }

        @Override
        public void flushFolder(Path folder) throws IOException {
            disk.flushFolder(folder);
        }

        @Override
        public byte[] read(Path path, int limit) throws IOException {
            return disk.read(path, limit);
        }

        @Override
        public void rename(Path from, Path to) throws IOException {
            disk.rename(from, to);
        }

        @Override
        public void delete(Path path) throws IOException {
            disk.delete(path);
        }
    }
}
