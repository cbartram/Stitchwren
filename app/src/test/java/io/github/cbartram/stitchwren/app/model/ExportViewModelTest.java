// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.ExportViewModel.Destination;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Format;
import io.github.cbartram.stitchwren.app.usb.EjectResult;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.AccessDeniedException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExportViewModelTest {
    @TempDir
    private Path computer;
    private Path stick;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
    private final FakeDrives drives = new FakeDrives();
    /** Saves wait here until a test lets them run, when it asks for that. */
    private final Queue<Runnable> waiting = new ArrayDeque<>();
    private boolean holdSaves;
    private final Executor saving = work -> {
        if (holdSaves) {
            waiting.add(work);
        } else {
            work.run();
        }
    };
    private final Queue<Runnable> waitingInBackground = new ArrayDeque<>();
    private boolean holdBackground;
    private final Executor background = work -> {
        if (holdBackground) {
            waitingInBackground.add(work);
        } else {
            work.run();
        }
    };
    private final ExportViewModel export = new ExportViewModel(designs, machines, drives, Disk.system(),
            background, saving, Runnable::run);

    @BeforeEach
    void makeDrive() throws IOException {
        stick = Files.createDirectory(computer.resolve("STICK"));
    }

    @Test
    void offersPesFirstUnderASafeName() throws Exception {
        open("My Rose!.pes", square(0));

        export.start();

        assertThat(export.formatProperty().get()).isEqualTo(Format.PES);
        assertThat(Format.values()[0]).isEqualTo(Format.PES);
        assertThat(export.fileNameProperty().get()).isEqualTo("My_Rose.pes");
        export.nameProperty().set("../évil name.PES");
        assertThat(export.fileNameProperty().get()).isEqualTo("evil_name.pes");
        export.formatProperty().set(Format.DST);
        assertThat(export.fileNameProperty().get()).isEqualTo("evil_name.dst");
    }

    @Test
    void savesToTheOnlyDriveAndOffersToEjectIt() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));

        assertThat(export.canSaveProperty().get()).isTrue();
        export.save();

        assertThat(names(stick)).containsExactly("rose.pes");
        assertThat(export.savedProperty().get().success()).isTrue();
        assertThat(export.savedProperty().get().message()).contains("Saved rose.pes to KINGSTON")
                .contains("Eject the drive");
        assertThat(export.ejectableProperty().get()).isEqualTo(drive());

        drives.result = new EjectResult.StillInUse();
        export.eject();
        assertThat(export.ejectedProperty().get().success()).isFalse();
        assertThat(export.ejectedProperty().get().message()).startsWith("KINGSTON: ").contains("still in use");
        assertThat(export.savedProperty().get().success()).isTrue();
        assertThat(export.savedProperty().get().message()).contains("Saved rose.pes").contains("Eject the drive");
        assertThat(export.ejectableProperty().get()).isNotNull();

        drives.result = new EjectResult.Done();
        export.eject();
        assertThat(export.ejectedProperty().get().message()).contains("pull out");
        assertThat(export.savedProperty().get().message()).contains("Saved rose.pes")
                .doesNotContain("Eject the drive");
        assertThat(export.ejectableProperty().get()).isNull();
        assertThat(export.destinationProperty().get()).isNull();
    }

    @Test
    void aFolderNeedsNoDrivesAndOffersNoEject() throws Exception {
        open("rose.pes", square(0));
        drives.broken = true;
        export.start();

        export.select(new Destination.Folder(stick));
        export.save();

        assertThat(names(stick)).containsExactly("rose.pes");
        assertThat(export.ejectableProperty().get()).isNull();
    }

    @Test
    void choosesNoDriveByItselfWhenThereAreTwo() throws Exception {
        open("rose.pes", square(0));
        export.start();

        export.showDrives(List.of(drive(), new Volume("2", "KINGSTON", computer, "FAT32", 100, 50)));

        assertThat(export.destinationProperty().get()).isNull();
        assertThat(export.canSaveProperty().get()).isFalse();
    }

    @Test
    void forgetsADriveThatIsPulledOutAndChoosesNoOtherByItself() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));

        export.showDrives(List.of());
        export.showDrives(List.of(new Volume("2", "OTHER", computer, "FAT32", 100, 50)));

        assertThat(export.destinationProperty().get()).isNull();
        assertThat(export.canSaveProperty().get()).isFalse();
        assertThat(export.noticeProperty().get()).contains("isn't there anymore");
    }

    @Test
    void writesNothingWhenAnotherDriveIsAtThePath() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        drives.found = List.of(new Volume("other", "KINGSTON", stick, "FAT32", 100, 50));

        export.save();

        assertThat(names(stick)).isEmpty();
        assertThat(export.savedProperty().get().message()).contains("Nothing was saved");
        assertThat(export.busyProperty().get()).isFalse();

        drives.broken = true;
        export.save();
        assertThat(names(stick)).isEmpty();
        assertThat(export.savedProperty().get().message()).contains("couldn't check");
    }

    @Test
    void anErrorBlocksSavingInBothKindsAndPlaces() throws Exception {
        open("wide.pes", square(70));
        export.start();
        export.showDrives(List.of(drive()));

        for (Format format : Format.values()) {
            export.formatProperty().set(format);
            assertThat(export.findingsProperty().get()).extracting(Finding::code).contains("OUTSIDE_FIELD");
            assertThat(export.canSaveProperty().get()).isFalse();
            export.save();
            export.replace();
            export.select(new Destination.Folder(stick));
            export.save();
        }

        assertThat(names(stick)).isEmpty();
    }

    @Test
    void aFixAllowsSavingAndUndoingItBlocksItAgain() throws Exception {
        open("wide.pes", square(70));
        export.start();
        export.select(new Destination.Folder(stick));
        Finding outside = export.findingsProperty().get().getFirst();

        assertThat(designs.applyFix(outside, export.checkedPlan())).isTrue();
        assertThat(export.canSaveProperty().get()).isTrue();

        designs.undo();
        assertThat(export.canSaveProperty().get()).isFalse();
    }

    @Test
    void writesExactlyWhatWasCheckedWhenThePlanChangesDuringTheSave() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.select(new Destination.Folder(stick));
        StitchPlan checked = designs.planProperty().get();
        holdSaves = true;

        export.save();
        designs.recolorBlock(0, PecPalette.threads().get(30));
        assertThat(export.busyProperty().get()).isTrue();
        assertThat(export.canSaveProperty().get()).isFalse();
        waiting.remove().run();

        assertThat(Files.readAllBytes(stick.resolve("rose.pes")))
                .isEqualTo(new PesCodec().write(checked, new WriteOptions("rose")));
        assertThat(export.canSaveProperty().get()).isTrue();
    }

    @Test
    void asksBeforeItReplacesAndNamesTheFile() throws Exception {
        Path old = Files.write(stick.resolve("rose.pes"), new byte[] {1});
        open("rose.pes", square(0));
        export.start();
        export.select(new Destination.Folder(stick));

        export.save();
        assertThat(export.questionProperty().get()).contains("already a file called rose.pes");
        assertThat(export.canSaveProperty().get()).isFalse();
        export.keep();
        assertThat(Files.size(old)).isEqualTo(1);

        export.save();
        export.replace();
        assertThat(Files.size(old)).isGreaterThan(1);
        assertThat(export.questionProperty().get()).isEmpty();
    }

    @Test
    void anAnswerNoLongerCountsAfterSomethingChanged() throws Exception {
        Path old = Files.write(stick.resolve("rose.pes"), new byte[] {1});
        open("rose.pes", square(0));
        export.start();
        export.select(new Destination.Folder(stick));
        export.save();

        export.nameProperty().set("tulip");
        export.replace();

        assertThat(export.questionProperty().get()).isEmpty();
        assertThat(Files.size(old)).isEqualTo(1);
        assertThat(names(stick)).containsExactly("rose.pes");
    }

    @Test
    void replacesAlsoWhenTheFreeSpaceOfTheDriveChangedSinceTheQuestion() throws Exception {
        Path old = Files.write(stick.resolve("rose.pes"), new byte[] {1});
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        export.save();

        export.showDrives(List.of(new Volume("1", "KINGSTON", stick, "FAT32", 16_000_000_000L, 7)));
        export.replace();

        assertThat(Files.size(old)).isGreaterThan(1);
        assertThat(export.savedProperty().get().success()).isTrue();
    }

    @Test
    void asksNothingAboutADesignThatChangedWhileSaving() throws Exception {
        Path old = Files.write(stick.resolve("rose.pes"), new byte[] {1});
        open("rose.pes", square(0));
        export.start();
        export.select(new Destination.Folder(stick));
        holdSaves = true;

        export.save();
        designs.recolorBlock(0, PecPalette.threads().get(30));
        waiting.remove().run();

        assertThat(export.questionProperty().get()).isEmpty();
        assertThat(export.savedProperty().get().message()).contains("Nothing was saved");
        assertThat(Files.size(old)).isEqualTo(1);
    }

    @Test
    void offersNoEjectOfAnEarlierDriveAfterSavingSomewhereElse() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        export.save();

        export.select(new Destination.Folder(computer.resolve("gone")));
        export.save();

        assertThat(export.ejectableProperty().get()).isNull();
    }

    @Test
    void anEjectKeepsItsResultApartFromTheSave() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        export.save();
        export.save();
        export.keep();

        export.eject();

        assertThat(export.savedProperty().get().success()).isFalse();
        assertThat(export.savedProperty().get().message()).startsWith("Nothing was saved");
        assertThat(export.ejectedProperty().get().message()).startsWith("KINGSTON: ");
    }

    @Test
    void aRunningEjectSaysToLeaveTheDriveInAndShowsNoResultOfItsOwn() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        export.save();
        holdSaves = true;

        export.eject();

        assertThat(export.runningProperty().get().title()).isEqualTo("Ejecting…");
        assertThat(export.runningProperty().get().message()).contains("Don't pull the drive out yet.");
        assertThat(export.ejectedProperty().get()).isNull();
        assertThat(waitingInBackground).isEmpty();
        waiting.remove().run();
        assertThat(export.runningProperty().get()).isNull();
        assertThat(export.ejectedProperty().get().success()).isTrue();
    }

    @Test
    void aRunningSaveSaysToLeaveTheDriveIn() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        holdSaves = true;

        export.save();

        assertThat(export.runningProperty().get().message()).contains("rose.pes").contains("Don't pull the drive");
        assertThat(export.savedProperty().get()).isNull();
    }

    @Test
    void forgetsADriveThatDisappearedWhileASaveOrAnEjectRan() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        holdSaves = true;
        export.save();

        export.showDrives(List.of());
        waiting.remove().run();

        assertThat(export.destinationProperty().get()).isNull();
        assertThat(export.canSaveProperty().get()).isFalse();
        assertThat(export.ejectableProperty().get()).isNull();
        assertThat(export.noticeProperty().get()).contains("isn't there anymore");
        assertThat(export.savedProperty().get().message()).doesNotContain("Eject the drive");

        holdSaves = false;
        export.showDrives(List.of(drive()));
        export.select(new Destination.Drive(drive()));
        export.save();
        export.replace();
        drives.result = new EjectResult.StillInUse();
        holdSaves = true;
        export.eject();
        export.showDrives(List.of());
        waiting.remove().run();
        assertThat(export.destinationProperty().get()).isNull();
        assertThat(export.ejectableProperty().get()).isNull();
        assertThat(export.canSaveProperty().get()).isFalse();
    }

    @Test
    void dropsADriveThatLeftAndCameBackWhileASaveRan() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        holdSaves = true;
        export.save();

        export.showDrives(List.of());
        export.showDrives(List.of(drive()));
        waiting.remove().run();

        assertThat(export.destinationProperty().get()).isNull();
        assertThat(export.canSaveProperty().get()).isFalse();
        assertThat(export.ejectableProperty().get()).isNull();
        assertThat(export.noticeProperty().get()).contains("KINGSTON went away").contains("Choose it again");
        assertThat(export.savedProperty().get().message()).doesNotContain("Eject the drive");
    }

    @Test
    void dropsADriveThatLeftAndCameBackWhileAnEjectRan() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive()));
        export.save();
        export.select(new Destination.Folder(computer));
        drives.result = new EjectResult.StillInUse();
        holdSaves = true;
        export.eject();

        export.showDrives(List.of());
        export.showDrives(List.of(drive()));
        waiting.remove().run();

        assertThat(export.ejectableProperty().get()).isNull();
        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Folder(computer));
        assertThat(export.noticeProperty().get()).contains("KINGSTON went away");
    }

    @Test
    void checksNeverSayThatAllIsWellBesideAWarning() throws Exception {
        Path file = Files.write(computer.resolve("rose.dst"), new DstCodec().write(square(0), new WriteOptions("x")));
        designs.open(file);
        export.start();

        assertThat(export.findingsProperty().get()).extracting(Finding::code).containsOnly("READ");
        assertThat(export.checkStatusProperty().get()).isEmpty();
        export.formatProperty().set(Format.DST);
        assertThat(export.checkStatusProperty().get()).startsWith("Checked as a DST file.")
                .contains("main window checks a PES file").doesNotContain("No problems");
    }

    @Test
    void neverChoosesByItselfOnceThereWereTwoDrives() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.showDrives(List.of(drive(), new Volume("2", "OTHER", computer, "FAT32", 100, 50)));

        export.showDrives(List.of(drive()));

        assertThat(export.destinationProperty().get()).isNull();
    }

    @Test
    void saysThatItLooksForDrivesAndLaterThatTheyCantBeListed() throws Exception {
        open("rose.pes", square(0));
        export.start();
        assertThat(export.driveStatusProperty().get()).startsWith("Looking");

        export.drivesNotListed();
        assertThat(export.driveStatusProperty().get()).contains("can't be listed").contains("folder");
        export.select(new Destination.Folder(stick));
        assertThat(export.canSaveProperty().get()).isTrue();

        export.showDrives(List.of());
        assertThat(export.driveStatusProperty().get()).startsWith("No USB drive found");
        export.drivesNotListed();
        assertThat(export.driveStatusProperty().get()).startsWith("No USB drive found");
    }

    @Test
    void saysWhatIsBeingSaved() throws Exception {
        open("wide.pes", square(70));
        export.start();

        designs.recolorBlock(0, PecPalette.threads().get(30));
        designs.applyFix(export.findingsProperty().get().getFirst(), export.checkedPlan());

        assertThat(export.summaryProperty().get()).contains("wide.pes", "Size: 5.0 × 9.5 mm", "Thread changes: 0",
                "Threads: changed by you", "Fixes: Center it");
    }

    @Test
    void saysThatItIsTheOpenedFile() throws Exception {
        Path opened = open("rose.pes", square(0));
        byte[] original = Files.readAllBytes(opened);
        designs.recolorBlock(0, PecPalette.threads().get(30));
        export.start();
        export.select(new Destination.Folder(computer));

        export.save();

        assertThat(export.questionProperty().get()).contains("the file you opened");
        assertThat(Files.readAllBytes(opened)).isEqualTo(original);
        export.replace();
        assertThat(Files.readAllBytes(opened)).isNotEqualTo(original);
    }

    @Test
    void aPlanWhoseFileCantBeReadBackDoesntCountAsSaved() throws Exception {
        open("rose.pes", square(0));
        designs.recolorBlock(0, PecPalette.threads().get(7));
        Disk real = Disk.system();
        boolean[] holding = new boolean[1];
        boolean[] renamed = new boolean[1];
        Path target = stick.resolve("rose.pes");
        Disk disk = (Disk) Proxy.newProxyInstance(Disk.class.getClassLoader(), new Class<?>[] {Disk.class},
                (proxy, method, arguments) -> {
                    renamed[0] |= holding[0] && method.getName().equals("rename") && arguments[1].equals(target);
                    if (renamed[0] && method.getName().equals("read") && arguments[0].equals(target)) {
                        throw new AccessDeniedException(target.toString());
                    }
                    if (method.isDefault()) {
                        return InvocationHandler.invokeDefault(proxy, method, arguments);
                    }
                    try {
                        return method.invoke(real, arguments);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        ExportViewModel again = new ExportViewModel(designs, machines, drives, disk, background, saving,
                Runnable::run);
        again.start();
        again.select(new Destination.Folder(stick));
        again.save();
        assertThat(designs.unsavedChanges()).isEmpty();

        designs.recolorBlock(0, PecPalette.threads().get(9));
        holding[0] = true;
        again.save();
        again.replace();

        assertThat(again.savedProperty().get().message()).contains("couldn't be read back");
        // Neither the plan of this save counts, nor the one that was saved to the same file before.
        assertThat(designs.unsavedChanges()).isPresent();
        designs.undo();
        assertThat(designs.unsavedChanges()).isPresent();
    }

    @Test
    void saysWhatWentWrong() throws Exception {
        open("rose.pes", square(0));
        export.start();
        export.select(new Destination.Folder(computer.resolve("gone")));

        export.save();

        assertThat(export.savedProperty().get().success()).isFalse();
        assertThat(export.savedProperty().get().message()).startsWith("Nothing was saved");
        assertThat(export.ejectableProperty().get()).isNull();
    }

    private Volume drive() {
        return new Volume("1", "KINGSTON", stick, "FAT32", 16_000_000_000L, 15_000_000_000L);
    }

    private Path open(String name, StitchPlan plan) throws Exception {
        Path file = Files.write(computer.resolve(name), new PesCodec().write(plan, new WriteOptions("x")));
        designs.open(file);
        drives.found = List.of(drive());
        return file;
    }

    /** A small square that starts at the given distance right of the center, in millimeters. */
    private static StitchPlan square(double left) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(left, 0)));
        for (int i = 0; i < 20; i++) {
            commands.add(new Command.Stitch(new Point(left + i % 2 * 5, i * 0.5)));
        }
        return new StitchPlan(List.of(new StitchBlock(PecPalette.threads().get(4), commands)));
    }

    private static List<String> names(Path folder) {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final class FakeDrives implements VolumeService {
        private List<Volume> found = List.of();
        private EjectResult result = new EjectResult.Done();
        private boolean broken;

        @Override
        public List<Volume> drives() throws IOException {
            if (broken) {
                throw new IOException("can't ask");
            }
            return found;
        }

        @Override
        public EjectResult eject(Volume volume) {
            return result;
        }

        @Override
        public Set<String> mounted() {
            return Set.of();
        }
    }
}
