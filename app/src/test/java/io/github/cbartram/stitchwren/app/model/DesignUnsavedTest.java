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
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            blocks.add(new StitchBlock(PecPalette.threads().get(i + 1), List.of(new Command.Jump(new Point(i, 0)),
                    new Command.Stitch(new Point(i, 0)), new Command.Stitch(new Point(i, 2)))));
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
                new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)), noDrives, Disk.system(),
                Runnable::run, Runnable::run, Runnable::run);
        designs.recolorBlock(0, other());

        export.start();
        export.select(new ExportViewModel.Destination.Folder(Files.createDirectory(folder.resolve("saved"))));
        export.save();

        assertThat(export.savedProperty().get().success()).isTrue();
        assertThat(designs.unsavedChanges()).isEmpty();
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
        designs.saved(designs.planProperty().get());

        assertThat(designs.mayDiscard()).isTrue();
        assertThat(questions).isEmpty();

        designs.recolorBlock(1, other());

        assertThat(designs.mayDiscard()).isFalse();
    }

    @Test
    void changesThatWereTakenBackAskNothing() {
        designs.recolorBlock(0, other());
        designs.saved(designs.planProperty().get());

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
