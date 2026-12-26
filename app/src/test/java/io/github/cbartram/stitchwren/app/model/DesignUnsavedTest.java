// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.usb.EjectResult;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignUnsavedTest {
    @TempDir
    Path folder;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final List<DesignViewModel.Unsaved> questions = new ArrayList<>();
    private boolean answer;
    private Path rose;
    private Path leaf;

    @BeforeEach
    void open() throws Exception {
        rose = pes("rose.pes");
        leaf = pes("leaf.pes");
        designs.askBeforeDiscarding(unsaved -> {
            questions.add(unsaved);
            return answer;
        });
        designs.open(rose);
    }

    private Path pes(String name) throws Exception {
        return pes(name, 0);
    }

    /** Two parts side by side, this far to the right of the hoop center. */
    private Path pes(String name, double right) throws Exception {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            double x = right + i;
            blocks.add(new StitchBlock(PecPalette.threads().get(i + 1), List.of(new Command.Jump(new Point(x, 0)),
                    new Command.Stitch(new Point(x, 0)), new Command.Stitch(new Point(x, 2)))));
        }
        byte[] bytes = new PesCodec().write(new StitchPlan(blocks), new WriteOptions("test"));
        return Files.write(folder.resolve(name), bytes);
    }

    private static ThreadColor other() {
        return PecPalette.threads().get(20);
    }

    private String openName() {
        return designs.design().orElseThrow().name();
    }

    @Test
    void aSaveFromTheSaveDialogCounts() throws Exception {
        designs.recolorBlock(0, other());

        save(ExportViewModel.Format.PES);

        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aDstSaveDoesntCountForChangedThreads() throws Exception {
        designs.recolorBlock(0, other());

        save(ExportViewModel.Format.DST);

        assertThat(designs.unsavedChanges()).hasValueSatisfying(unsaved -> assertThat(unsaved.changes())
                .singleElement().asString().contains("threads that you changed", "DST file holds no colors"));
        save(ExportViewModel.Format.PES);
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aDstSaveCountsForFixes() throws Exception {
        designs.open(pes("wide.pes", 80));
        Finding outside = PlanValidator.validate(designs.planProperty().get(),
                        MachineProfiles.load(MachineProfiles.DEFAULT_ID)).stream()
                .filter(finding -> finding.code().equals("OUTSIDE_FIELD"))
                .findFirst().orElseThrow();
        designs.applyFix(outside, designs.planProperty().get());
        assertThat(designs.unsavedChanges()).isPresent();

        save(ExportViewModel.Format.DST);

        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void afterTheOpenedFileWasReplacedItsFirstStateIsAChange() throws Exception {
        designs.recolorBlock(0, other());
        ExportViewModel export = export(Disk.system(), Runnable::run);

        export.select(new ExportViewModel.Destination.Folder(folder));
        export.save();
        export.replace();
        assertThat(export.savedProperty().get().success()).isTrue();
        assertThat(designs.unsavedChanges()).isEmpty();
        designs.resetColors();

        assertThat(designs.unsavedChanges()).hasValueSatisfying(unsaved -> assertThat(unsaved.changes())
                .singleElement().asString().contains("saved over the file you opened"));
    }

    @Test
    void aSaveToAnotherFileLeavesTheFirstStateSafe() throws Exception {
        designs.recolorBlock(0, other());
        save(ExportViewModel.Format.PES);

        designs.resetColors();

        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void noWayOutWhileASaveRunsAndNobodyIsAsked() throws Exception {
        designs.recolorBlock(0, other());
        List<Runnable> waiting = new ArrayList<>();
        ExportViewModel export = export(Disk.system(), waiting::add);
        export.select(new ExportViewModel.Destination.Folder(Files.createTempDirectory(folder, "saved")));
        export.save();
        List<String> shown = new ArrayList<>();

        assertThat(export.mayLeave(() -> shown.add("step"))).isFalse();
        assertThat(shown).containsExactly("step");
        assertThat(questions).isEmpty();

        waiting.forEach(Runnable::run);
        assertThat(export.mayLeave(() -> shown.add("step"))).isTrue();
        assertThat(shown).hasSize(1);
    }

    @Test
    void aDriveThatHangsCanBeGivenUpOn() throws Exception {
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        Disk hanging = (Disk) Proxy.newProxyInstance(Disk.class.getClassLoader(), new Class<?>[]{Disk.class},
                (_, method, arguments) -> {
                    if (method.getName().equals("write")) {
                        writing.countDown();
                        answer.await();
                    }
                    try {
                        return method.invoke(Disk.system(), arguments);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        try (ExecutorService saving = Executors.newSingleThreadExecutor()) {
            ExportViewModel export = export(hanging, saving);
            export.select(new ExportViewModel.Destination.Folder(Files.createTempDirectory(folder, "saved")));
            export.save();
            assertThat(writing.await(10, TimeUnit.SECONDS)).isTrue();

            assertThat(export.abandon()).isFalse();
            export.noAnswer();
            assertThat(export.stuckProperty().get()).isTrue();
            assertThat(export.mayLeave(() -> { })).isFalse();
            assertThat(export.abandon()).isTrue();
            assertThat(export.abandoned()).isTrue();
            answer.countDown();
        }
    }

    private ExportViewModel export(Disk disk, Executor saving) {
        VolumeService noDrives = new VolumeService() {
            @Override
            public List<Volume> drives() {
                return List.of();
            }

            @Override
            public EjectResult eject(Volume volume) {
                return new EjectResult.Done();
            }

            @Override
            public Set<String> mounted() {
                return Set.of();
            }
        };
        ExportViewModel export = new ExportViewModel(designs,
                new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)), noDrives, disk,
                Runnable::run, saving, Runnable::run);
        export.start();
        return export;
    }

    private void save(ExportViewModel.Format format) throws Exception {
        ExportViewModel export = export(Disk.system(), Runnable::run);

        export.formatProperty().set(format);
        export.select(new ExportViewModel.Destination.Folder(Files.createTempDirectory(folder, "saved")));
        export.save();

        assertThat(export.savedProperty().get().success()).isTrue();
    }

    @Test
    void nothingChangedAsksNothing() {
        assertThat(designs.unsavedChanges()).isEmpty();
        assertThat(designs.mayDiscard()).isTrue();

        designs.open(leaf);

        assertThat(openName()).isEqualTo("leaf.pes");
        assertThat(questions).isEmpty();
    }

    @Test
    void keepingTheChangesKeepsTheDesign() {
        designs.recolorBlock(0, other());
        StitchPlan changed = designs.planProperty().get();

        designs.open(leaf);

        assertThat(openName()).isEqualTo("rose.pes");
        assertThat(designs.planProperty().get()).isSameAs(changed);
        assertThat(designs.loadingProperty().get()).isFalse();
        assertThat(questions).containsExactly(
                new DesignViewModel.Unsaved("rose.pes", List.of("The threads that you changed")));
    }

    @Test
    void theChangesGoWhenThatIsTheAnswer() {
        designs.recolorBlock(0, other());
        answer = true;

        designs.open(leaf);

        assertThat(openName()).isEqualTo("leaf.pes");
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void savedChangesAskNothingUntilThereAreNewOnes() {
        designs.recolorBlock(0, other());
        designs.saved(designs.planProperty().get(), true, null);

        assertThat(designs.mayDiscard()).isTrue();
        assertThat(questions).isEmpty();

        designs.recolorBlock(1, other());

        assertThat(designs.mayDiscard()).isFalse();
    }

    @Test
    void changesThatWereTakenBackAskNothing() {
        designs.recolorBlock(0, other());
        designs.saved(designs.planProperty().get(), true, null);

        designs.resetColors();

        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aFileThatCantBeOpenedAsksNothing() throws Exception {
        designs.recolorBlock(0, other());

        designs.open(Files.writeString(folder.resolve("broken.pes"), "not a design"));

        assertThat(questions).isEmpty();
        assertThat(designs.problemProperty().get()).isNotNull();
    }

    @Test
    void asksOnlyOnceAtATime() {
        List<Boolean> inner = new ArrayList<>();
        designs.askBeforeDiscarding(_ -> {
            inner.add(designs.mayDiscard());
            return true;
        });
        designs.recolorBlock(0, other());

        assertThat(designs.mayDiscard()).isTrue();
        assertThat(inner).containsExactly(false);
    }
}
