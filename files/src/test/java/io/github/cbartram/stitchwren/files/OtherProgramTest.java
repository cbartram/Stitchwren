// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** Another program that replaces, locks or deletes the file while it is saved, at each step of a save. */
class OtherProgramTest {
    private static final byte[] OTHER = "what another program wrote".repeat(40).getBytes();
    private static final byte[] OLD_DESIGN = "the design from before".getBytes();

    enum Deed {
        REPLACES, LOCKS, DELETES
    }

    enum Moment {
        BEFORE_CREATE, BEFORE_WRITE, BEFORE_FLUSH, BEFORE_RENAME, AFTER_RENAME
    }

    @TempDir
    private Path folder;

    /** A drive on which something else happens to one file at one moment. */
    private static final class Busy implements Disk {
        private final Disk real = Disk.system();
        private final Path file;
        private final Moment moment;
        private final Deed deed;
        private boolean locked;
        private boolean done;

        Busy(Path file, Moment moment, Deed deed) {
            this.file = file;
            this.moment = moment;
            this.deed = deed;
        }

        private void now(Moment here) throws IOException {
            if (here != moment || done) {
                return;
            }
            done = true;
            switch (deed) {
                case REPLACES -> Files.write(file, OTHER);
                case DELETES -> Files.deleteIfExists(file);
                case LOCKS -> locked = true;
            }
        }

        @Override
        public Kind kind(Path path) throws IOException {
            return real.kind(path);
        }

        @Override
        public boolean isFolder(Path path) throws IOException {
            return real.isFolder(path);
        }

        @Override
        public List<String> list(Path at) throws IOException {
            return real.list(at);
        }

        @Override
        public void create(Path path) throws IOException {
            now(Moment.BEFORE_CREATE);
            real.create(path);
        }

        @Override
        public void write(Path path, byte[] content) throws IOException {
            now(Moment.BEFORE_WRITE);
            real.write(path, content);
        }

        @Override
        public void flush(Path path) throws IOException {
            now(Moment.BEFORE_FLUSH);
            real.flush(path);
        }

        @Override
        public void flushFolder(Path path) {
        }

        @Override
        public byte[] read(Path path, int limit) throws IOException {
            if (locked && path.equals(file)) {
                throw new AccessDeniedException(path.toString());
            }
            return real.read(path, limit);
        }

        @Override
        public void rename(Path from, Path to) throws IOException {
            if (to.equals(file)) {
                now(Moment.BEFORE_RENAME);
                if (locked && Files.exists(to)) {
                    throw new AccessDeniedException(to.toString());
                }
            }
            real.rename(from, to);
            if (to.equals(file)) {
                now(Moment.AFTER_RENAME);
            }
        }

        @Override
        public void delete(Path path) throws IOException {
            real.delete(path);
        }
    }

    static Stream<Arguments> cases() {
        List<Arguments> all = new ArrayList<>();
        for (Moment moment : Moment.values()) {
            for (Deed deed : Deed.values()) {
                all.add(Arguments.of(moment, deed, true));
                all.add(Arguments.of(moment, deed, false));
            }
        }
        return all.stream();
    }

    @ParameterizedTest
    @MethodSource("cases")
    void aDesignKeepsAWholeVersionAndTheMessageIsTrue(Moment moment, Deed deed, boolean old) throws Exception {
        byte[] ours = "the design that is saved now".repeat(30).getBytes();
        Path file = folder.resolve("rose.pes");
        if (old) {
            Files.write(file, OLD_DESIGN);
        }

        SaveResult result = SafeWrite.into(new Busy(file, moment, deed), folder, "rose.pes", ours, true,
                SafeWrite.Agreement.ANY);

        check(result, file, ours, old ? OLD_DESIGN : null, deed);
    }

    @ParameterizedTest
    @MethodSource("cases")
    void aProjectKeepsAWholeVersionAndTheMessageIsTrue(Moment moment, Deed deed, boolean old) throws Exception {
        byte[] before = Projects.encoded(Document.EMPTY);
        byte[] ours = "the project that is saved now".repeat(30).getBytes();
        Path file = folder.resolve("work.stitchwren");
        if (old) {
            Files.write(file, before);
        }

        SaveResult result = ProjectFiles.save(new Busy(file, moment, deed), file, ours, false,
                old ? Set.of(ProjectFiles.digest(before)) : Set.of());

        check(result, file, ours, old ? before : null, deed);
    }

    private void check(SaveResult result, Path file, byte[] ours, byte[] old, Deed deed) throws IOException {
        if (result instanceof SaveResult.Saved) {
            assertThat(Files.readAllBytes(file)).isEqualTo(ours);
        } else if (old != null && deed != Deed.DELETES && !(result instanceof SaveResult.Changed)) {
            assertThat(contents()).as("%s", result).anyMatch(bytes -> Arrays.equals(bytes, old));
        }
        if (deed == Deed.REPLACES && !(result instanceof SaveResult.Saved)) {
            assertThat(contents()).as("%s", result).anyMatch(bytes -> Arrays.equals(bytes, OTHER));
        }
        if (result instanceof SaveResult.Unconfirmed(_, String message) && ProjectFiles.isProject(file.toString())) {
            assertThat(message).doesNotContain("Don't sew");
        } else if (result instanceof SaveResult.Unconfirmed(_, String message)) {
            assertThat(message).contains("Don't sew");
        }
        try (Stream<Path> left = Files.list(folder)) {
            assertThat(left.map(path -> path.getFileName().toString())).noneMatch(name -> name.endsWith(".tmp"));
        }
    }

    private List<byte[]> contents() throws IOException {
        List<byte[]> all = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path path : files.toList()) {
                all.add(Files.readAllBytes(path));
            }
        }
        return all;
    }

    /** A drive on which the rename puts these bytes under the name, and throws when told to. */
    private static Disk mangling(Path file, byte[] instead, boolean thrown) {
        return new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                if (to.equals(file)) {
                    Files.write(to, instead);
                    if (thrown) {
                        throw new IOException("Rename failed halfway");
                    }
                }
            }
        };
    }

    @ParameterizedTest
    @CsvSource({"false, 3", "false, 1000", "true, 60"})
    void aBrokenDesignIsMovedAsideAndTheOneFromBeforeIsKeptBesideIt(boolean thrown, int missing) throws Exception {
        byte[] ours = "the design that is saved now".repeat(100).getBytes();
        byte[] broken = Arrays.copyOf(ours, ours.length - missing);
        broken[1] ^= 1;
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);

        SaveResult result = SafeWrite.into(mangling(file, broken, thrown), folder, "rose.pes", ours, true,
                SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message())
                .contains("rose.pes.unchecked", "rose.pes.before", "Don't sew");
        assertThat(file).doesNotExist();
        assertThat(folder.resolve("rose.pes.unchecked")).hasBinaryContent(broken);
        assertThat(folder.resolve("rose.pes.before")).hasBinaryContent(OLD_DESIGN);
    }

    @Test
    void aDesignOfTheSameLengthFromASecondStartIsNeverReplacedByTheOldOne() throws Exception {
        byte[] ours = "first ".repeat(50).getBytes();
        byte[] second = "other ".repeat(50).getBytes();
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);

        SafeWrite.into(mangling(file, second, false), folder, "rose.pes", ours, true, SafeWrite.Agreement.ANY);

        assertThat(file).doesNotExist();
        assertThat(folder.resolve("rose.pes.unchecked")).hasBinaryContent(second);
    }

    @Test
    void namesThatAreTakenAreNeverWrittenOver() throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);
        Files.write(folder.resolve("rose.pes.before"), OTHER);
        Files.write(folder.resolve("rose.pes.unchecked"), OTHER);

        SafeWrite.into(mangling(file, new byte[] {1}, false), folder, "rose.pes", "new".getBytes(), true,
                SafeWrite.Agreement.ANY);

        assertThat(folder.resolve("rose.pes.before")).hasBinaryContent(OTHER);
        assertThat(folder.resolve("rose.pes.unchecked")).hasBinaryContent(OTHER);
        assertThat(folder.resolve("rose.pes-2.before")).hasBinaryContent(OLD_DESIGN);
        assertThat(folder.resolve("rose.pes-2.unchecked")).hasBinaryContent(new byte[] {1});
    }

    @Test
    void aWholeProjectOfSomebodyElseStaysAndOursGoesBesideIt() throws Exception {
        byte[] theirs = Projects.encoded(Document.EMPTY);
        byte[] ours = "the project that is saved now".getBytes();
        Path file = folder.resolve("work.stitchwren");

        SaveResult result = SafeWrite.into(mangling(file, theirs, false), folder, "work.stitchwren", ours, true,
                SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("left there", "work-mine.stitchwren");
        assertThat(file).hasBinaryContent(theirs);
        assertThat(folder.resolve("work-mine.stitchwren")).hasBinaryContent(ours);
    }

    @Test
    void aDesignThatChangedWhileItWasWrittenIsAskedAbout() throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);
        Prepared prepared = new Prepared(null, new PesCodec(), "rose", List.of(), "new".getBytes());

        SaveResult result = prepared.save(new Busy(file, Moment.BEFORE_WRITE, Deed.REPLACES), folder, true);

        assertThat(result).isEqualTo(new SaveResult.Exists(file));
        assertThat(file).hasBinaryContent(OTHER);
    }

    @Test
    void anotherFileThanTheOneThatWasAskedAboutIsAskedAboutAgain() throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OTHER);
        Prepared prepared = new Prepared(null, new PesCodec(), "rose", List.of(), "new".getBytes());

        SaveResult result = prepared.save(Disk.system(), folder, true, ProjectFiles.digest(OLD_DESIGN));

        assertThat(result).isEqualTo(new SaveResult.Exists(file));
        assertThat(file).hasBinaryContent(OTHER);
    }

    @Test
    void aLockForAMomentIsWaitedOut() throws Exception {
        Path file = folder.resolve("work.stitchwren");
        Disk holding = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            private int refusals = 3;

            @Override
            public byte[] read(Path path, int limit) throws IOException {
                if (path.equals(file) && refusals > 0) {
                    refusals--;
                    throw new AccessDeniedException(path.toString());
                }
                return super.read(path, limit);
            }
        };

        assertThat(SafeWrite.toExactly(holding, folder, "work.stitchwren", OTHER, SafeWrite.Agreement.ANY))
                .isInstanceOf(SaveResult.Saved.class);
    }

    @Test
    void aChangeThatLandsWhileSavingIsFoundBeforeTheRename() throws Exception {
        byte[] before = Projects.encoded(Document.EMPTY);
        Path file = folder.resolve("work.stitchwren");
        Files.write(file, before);

        SaveResult result = ProjectFiles.save(new Busy(file, Moment.BEFORE_WRITE, Deed.REPLACES), file, before, true,
                Set.of(ProjectFiles.digest(before)));

        assertThat(result).isEqualTo(new SaveResult.Changed(file));
        assertThat(Files.readAllBytes(file)).isEqualTo(OTHER);
    }

    @Test
    void aDrivePulledDuringTheFirstSaveIsNotSaidToHoldAFile() throws Exception {
        Disk pulled = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            private boolean gone;

            @Override
            public Kind kind(Path path) {
                gone = true;
                return Kind.MISSING;
            }

            @Override
            public boolean isFolder(Path path) throws IOException {
                return !gone && super.isFolder(path);
            }
        };

        SaveResult result = SafeWrite.into(pulled, folder, "rose.pes", OTHER, false, SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Failed) result).message())
                .contains("couldn't look", "pulled out").doesNotContain("that is there");
    }

    /** A drive that mangles the rename onto a file, and has no room for a copy afterwards. */
    private static Disk full(Path file, boolean deletes) {
        return new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                if (to.equals(file)) {
                    Files.write(to, new byte[] {1});
                }
            }

            @Override
            public void write(Path path, byte[] content) throws IOException {
                if (path.getFileName().toString().startsWith("stitchwren-copy-")) {
                    super.write(path, Arrays.copyOf(content, 3));
                    throw new IOException("No space left on device");
                }
                super.write(path, content);
            }

            @Override
            public void delete(Path path) throws IOException {
                if (!deletes) {
                    throw new AccessDeniedException(path.toString());
                }
                super.delete(path);
            }
        };
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void aPartOfAKeptCopyIsRemovedOrElseNamed(boolean deletes) throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);

        SaveResult result = SafeWrite.into(full(file, deletes), folder, "rose.pes", OTHER, true,
                SafeWrite.Agreement.ANY);

        String message = ((SaveResult.Unconfirmed) result).message();
        assertThat(message).contains("couldn't keep a whole copy");
        if (deletes) {
            assertThat(folder.resolve("rose.pes.before")).doesNotExist();
            assertThat(message).doesNotContain("rose.pes.before");
        } else {
            assertThat(message).containsPattern("stitchwren-copy-\\S+\\.tmp").contains("isn't whole");
        }
    }

    /** A virus scanner that holds every file that was just renamed onto this name. */
    private static Disk holding(Path file) {
        return new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            private boolean renamed;

            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                renamed |= to.equals(file);
            }

            @Override
            public byte[] read(Path path, int limit) throws IOException {
                if (renamed && path.equals(file)) {
                    throw new AccessDeniedException(path.toString());
                }
                return super.read(path, limit);
            }

            @Override
            public void pause(long millis) {
            }
        };
    }

    @Test
    void aFileThatIsHeldForLongLeavesOneCopyAndCountsAsSavedOnceItIsSeen() throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);
        byte[] first = "the first save".getBytes();
        byte[] second = "the second save".getBytes();

        SafeWrite.into(holding(file), folder, "rose.pes", first, true, SafeWrite.Agreement.ANY);
        SaveResult next = SafeWrite.into(holding(file), folder, "rose.pes", second, true, SafeWrite.Agreement.ANY,
                ProjectFiles.digest(first));

        assertThat(((SaveResult.Unconfirmed) next).message()).contains("your last save wrote");
        try (Stream<Path> left = Files.list(folder)) {
            assertThat(left).containsExactlyInAnyOrder(file, folder.resolve("rose.pes.before"));
        }
        assertThat(folder.resolve("rose.pes.before")).hasBinaryContent(OLD_DESIGN);

        SaveResult seen = SafeWrite.into(holding(file), folder, "rose.pes", second, true, SafeWrite.Agreement.ANY,
                ProjectFiles.digest(second));

        assertThat(seen).isEqualTo(new SaveResult.Saved(file, List.of()));
    }

    /** A drive on which the save ends at a mangled file, and moving it aside fails after putting bytes at the target. */
    private static Disk failingToMove(Path file, byte[] atTarget) {
        return new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            @Override
            public void moveNew(Path from, Path to) throws IOException {
                if (!from.equals(file)) {
                    super.moveNew(from, to);
                    return;
                }
                if (atTarget != null) {
                    Files.write(to, atTarget);
                }
                throw new AccessDeniedException(from.toString());
            }

            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                if (to.equals(file)) {
                    Files.write(to, new byte[0]);
                }
            }
        };
    }

    @Test
    void whatLiesAtTheTargetOfAFailedMoveStaysAndIsNamed() throws Exception {
        Path file = folder.resolve("rose.pes");

        SaveResult result = SafeWrite.into(failingToMove(file, OTHER), folder, "rose.pes", "new".getBytes(), false,
                SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("rose.pes.unchecked may be there");
        assertThat(folder.resolve("rose.pes.unchecked")).hasBinaryContent(OTHER);
    }

    @Test
    void anEmptyFileThatCouldntBeMovedIsNotSaidToBeMoved() throws Exception {
        Path file = folder.resolve("rose.pes");

        SaveResult result = SafeWrite.into(failingToMove(file, null), folder, "rose.pes", OTHER, false,
                SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("couldn't move aside")
                .doesNotContain("is now called");
    }

    @Test
    void whatAnotherProgramPutsUnderTheNameOfACopyAtTheLastMomentStays() throws Exception {
        Path file = folder.resolve("rose.pes");
        Path copy = folder.resolve("rose.pes.before");
        Files.write(file, OLD_DESIGN);
        Disk taking = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                Files.write(to, new byte[] {1});
            }

            @Override
            public void moveNew(Path from, Path to) throws IOException {
                if (to.equals(copy)) {
                    Files.write(to, OTHER);
                }
                Disk.system().moveNew(from, to);
            }
        };

        SaveResult result = SafeWrite.into(taking, folder, "rose.pes", "new".getBytes(), true,
                SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("kept as rose.pes-2.before");
        assertThat(copy).hasBinaryContent(OTHER);
        assertThat(folder.resolve("rose.pes-2.before")).hasBinaryContent(OLD_DESIGN);
    }

    @Test
    void aCopyThatWasMovedAlthoughTheDriveSaidNoIsNamedWhereItIs() throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);
        Disk denying = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                if (to.equals(file)) {
                    Files.write(to, new byte[] {1});
                }
            }

            @Override
            public void moveNew(Path from, Path to) throws IOException {
                super.moveNew(from, to);
                if (to.toString().endsWith(".before")) {
                    throw new IOException("The network name is no longer available");
                }
            }
        };

        SaveResult result = SafeWrite.into(denying, folder, "rose.pes", "new".getBytes(), true,
                SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("kept as rose.pes.before.")
                .doesNotContain("stitchwren-copy", "whole");
    }

    @Test
    void aWholeCopyThatIsHeldIsSaidToBeUnchecked() throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);
        Disk holding = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            private final Set<Path> held = new HashSet<>();

            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                held.add(to);
            }

            @Override
            public byte[] read(Path path, int limit) throws IOException {
                if (held.contains(path)) {
                    throw new AccessDeniedException(path.toString());
                }
                return super.read(path, limit);
            }

            @Override
            public void pause(long millis) {
            }
        };

        SaveResult result = SafeWrite.into(holding, folder, "rose.pes", OTHER, true, SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message())
                .contains("written as rose.pes.before, and it couldn't be checked yet")
                .doesNotContain("may not be whole");
        assertThat(folder.resolve("rose.pes.before")).hasBinaryContent(OLD_DESIGN);
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void aHiddenFileIsOnlyNamedWhenItIsThere(boolean there) throws Exception {
        Path companion = folder.resolve("._rose.pes");
        if (there) {
            Files.write(companion, new byte[] {0x00, 0x05, 0x16, 0x07});
        }
        Disk faulty = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            @Override
            public Kind kind(Path path) throws IOException {
                if (!there && path.getFileName().toString().startsWith("._")) {
                    throw new IOException("Input/output error");
                }
                return super.kind(path);
            }

            @Override
            public void delete(Path path) throws IOException {
                if (path.equals(companion)) {
                    throw new AccessDeniedException(path.toString());
                }
                super.delete(path);
            }
        };

        SaveResult result = SafeWrite.into(faulty, folder, "rose.pes", OTHER, false, SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Saved) result).notes()).hasSize(there ? 1 : 0);
    }

    @Test
    void theSystemNeverMovesOntoAFile() throws Exception {
        Path from = Files.write(folder.resolve("a"), OTHER);
        Path to = Files.write(folder.resolve("b"), OLD_DESIGN);

        assertThatThrownBy(() -> Disk.system().moveNew(from, to)).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(to).hasBinaryContent(OLD_DESIGN);
        assertThat(from).exists();
    }

    @Test
    void aCopyOfTheSameBytesIsNotWrittenASecondTime() throws Exception {
        Path file = folder.resolve("rose.pes");
        Files.write(file, OLD_DESIGN);
        Files.write(folder.resolve("rose.pes.before"), OLD_DESIGN);

        SaveResult result = SafeWrite.into(mangling(file, new byte[] {1}, false), folder, "rose.pes", OTHER, true,
                SafeWrite.Agreement.ANY);

        assertThat(((SaveResult.Unconfirmed) result).message()).contains("kept as rose.pes.before.");
        assertThat(folder.resolve("rose.pes-2.before")).doesNotExist();
    }

    @Test
    void oldLeftoversGoWithTheNextSaveAndNothingElse() throws Exception {
        List<String> stay = List.of("stitchwren-0.tmp", "stitchwren-0000000g.tmp", "stitchwren-00000001.tmp.bak",
                "my.tmp", "stitchwren-0000000b.tmp", "rose.pes.before", "rose.pes.unchecked");
        for (String name : stay) {
            Files.write(folder.resolve(name), OTHER);
            age(folder.resolve(name), name.endsWith("b.tmp") ? Duration.ofHours(1) : Duration.ofDays(30));
        }
        Path leftover = Files.write(folder.resolve("stitchwren-0000000a.tmp"), OTHER);
        age(leftover, Duration.ofDays(30));

        SafeWrite.into(Disk.system(), folder, "rose.pes", OTHER, false, SafeWrite.Agreement.ANY);

        assertThat(leftover).doesNotExist();
        assertThat(stay).allSatisfy(name -> assertThat(folder.resolve(name)).exists());
    }

    private static void age(Path file, Duration age) throws IOException {
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
    }
}
