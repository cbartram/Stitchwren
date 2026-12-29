// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.ProjectViewModel.Consent;
import io.github.cbartram.stitchwren.app.model.ProjectViewModel.Outcome;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.usb.EjectResult;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Projects together with undo and redo. */
class ProjectUndoTest {
    @TempDir
    Path folder;

    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private Executor background = Runnable::run;
    /** What fails of the drive, or nothing. */
    private String failing = "";
    private DesignViewModel designs;
    private ProjectViewModel projects;
    private Path project;

    @BeforeEach
    void start() throws Exception {
        project = folder.resolve("work.stitchwren");
        designs = new DesignViewModel(DesignFiles::read, task -> background.execute(task), Runnable::run);
        designs.askBeforeDiscarding(_ -> false);
        projects = new ProjectViewModel(designs, new SettingsStore(Optional.empty()), disk(), noDrives(),
                Runnable::run, Runnable::run);
        designs.open(Files.write(folder.resolve("rose.pes"), pes(10)));
    }

    private static VolumeService noDrives() {
        return new VolumeService() {
            @Override
            public List<Volume> drives() {
                return List.of();
            }

            @Override
            public EjectResult eject(Volume volume) {
                throw new AssertionError("Nothing ejects a drive here");
            }

            @Override
            public Set<String> mounted() {
                return Set.of();
            }
        };
    }

    /** Three parts of this many stitches each. */
    private static byte[] pes(int stitches) throws Exception {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            List<Command> commands = new ArrayList<>(List.of(new Command.Jump(new Point(i, 0))));
            for (int s = 0; s < stitches; s++) {
                commands.add(new Command.Stitch(new Point(i, s % 20)));
            }
            blocks.add(new StitchBlock(PecPalette.threads().get(i + 1), commands));
        }
        return new PesCodec().write(new StitchPlan(blocks), new WriteOptions("test"));
    }

    private Disk disk() {
        Disk real = Disk.system();
        return (Disk) Proxy.newProxyInstance(Disk.class.getClassLoader(), new Class<?>[] {Disk.class},
                (_, method, arguments) -> {
                    if (method.getName().equals(failing)) {
                        throw new IOException("No space left on device");
                    }
                    if (failing.equals("lose") && method.getName().equals("rename")) {
                        // The old file is gone and the new one never got its name.
                        Files.delete((Path) arguments[1]);
                        throw new IOException("The drive is gone");
                    }
                    try {
                        return method.invoke(real, arguments);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private Outcome save() {
        List<Outcome> outcomes = new ArrayList<>();
        assertThat(projects.save(project, Set.of(), outcomes::add)).isTrue();
        return outcomes.getFirst();
    }

    private void saveForTheMachine() {
        designs.saved(designs.planProperty().get(), true, null);
    }

    private void recolor(int block) {
        designs.recolorBlock(block, PecPalette.threads().get(20 + block));
    }

    private boolean asks() {
        return designs.unsavedChanges().isPresent();
    }

    private Document document() {
        return designs.documentProperty().get();
    }

    private Document onDisk() throws Exception {
        return ProjectFiles.decode(Files.readAllBytes(project));
    }

    @Test
    void undoBackToWhatTheProjectHoldsAsksNothingAndOneStepFurtherAsks() {
        recolor(0);
        save();
        recolor(1);

        designs.undo();
        assertThat(asks()).isFalse();
        // Here the design is as rose.pes has it, and the project holds something else.
        designs.undo();
        assertThat(asks()).isTrue();
        designs.redo();
        assertThat(asks()).isFalse();
    }

    @Test
    void onlyTheProjectCountsForADesignThatHasOne() {
        recolor(0);
        saveForTheMachine();
        recolor(1);
        save();

        // The file for the machine holds this, and the project doesn't.
        designs.undo();
        assertThat(asks()).isTrue();
        saveForTheMachine();
        assertThat(asks()).isTrue();
        designs.redo();
        assertThat(asks()).isFalse();
    }

    @Test
    void anOpenedProjectHasNothingToUndoAndResetGoesBackToTheThreadsOfTheFile() {
        StitchPlan asRead = designs.planProperty().get();
        recolor(0);
        save();
        recolor(1);
        designs.undo();

        designs.open(project);

        assertThat(designs.undoNameProperty().get()).isNull();
        assertThat(designs.redoNameProperty().get()).isNull();
        assertThat(asks()).isFalse();
        designs.undo();
        assertThat(designs.recoloredProperty().get()).isTrue();

        designs.resetColors();
        assertThat(designs.planProperty().get()).isEqualTo(asRead);
        assertThat(asks()).isTrue();
        designs.undo();
        assertThat(asks()).isFalse();
        assertThat(designs.undoNameProperty().get()).isNull();
    }

    @Test
    void fewerThreadChangesIsAChangeToTheProjectAndUndoTakesItBack() throws Exception {
        save();

        designs.setFewerThreadChanges(true);
        assertThat(asks()).isTrue();
        designs.undo();
        assertThat(asks()).isFalse();
        designs.redo();
        assertThat(asks()).isTrue();
        save();
        assertThat(asks()).isFalse();

        designs.open(project);
        assertThat(document().fewerThreadChanges()).isTrue();
        assertThat(asks()).isFalse();
    }

    /** A project with so many moved stitches that each change is worked out in the background. */
    private void openLargeProject() throws Exception {
        byte[] bytes = pes(8000);
        Document large = Document.EMPTY.add(new SourceFile("large.pes", "pes", FileBytes.of(bytes), List.of()),
                new PesCodec().read(ByteBuffer.wrap(bytes)).plan());
        ImportedDesign design = (ImportedDesign) large.objects().getFirst();
        large = large.with(design.withTransform(Transform.IDENTITY.movedTo(3, 3)));
        assertThat(PlanChain.run(large).plan().stitchCount()).isGreaterThan(DesignViewModel.QUICK_STITCHES);
        Files.write(project, ProjectFiles.encode(large, new byte[0]));
        designs.open(project);
        background = waiting::add;
    }

    @Test
    void whileThePlanIsWorkedOutWhatIsSavedIsTheDocumentOfTheWindow() throws Exception {
        openLargeProject();
        recolor(0);
        assertThat(designs.workingProperty().get()).isTrue();
        assertThat(asks()).isTrue();

        save();

        assertThat(onDisk()).isEqualTo(document());
        assertThat(asks()).isFalse();
        recolor(1);
        designs.undo();
        assertThat(asks()).isFalse();
        designs.undo();
        assertThat(asks()).isTrue();
        save();
        assertThat(onDisk()).isEqualTo(document());
        while (!waiting.isEmpty()) {
            waiting.removeFirst().run();
        }
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(asks()).isFalse();
    }

    @Test
    void aSaveThatFailsAfterAnUndoKeepsWhatIsOnTheDrive() throws Exception {
        recolor(0);
        save();
        Document first = document();
        recolor(1);
        save();
        Document second = document();
        designs.undo();
        failing = "write";

        assertThat(save()).isInstanceOf(Outcome.Failed.class);

        assertThat(onDisk()).isEqualTo(second).isNotEqualTo(first);
        assertThat(asks()).isTrue();
        designs.redo();
        assertThat(asks()).isFalse();
    }

    @Test
    void aFailedSaveThatLostTheFileCountsNothingAsSaved() {
        recolor(0);
        save();
        failing = "lose";

        assertThat(save()).isInstanceOf(Outcome.Failed.class);

        assertThat(project).doesNotExist();
        assertThat(asks()).isTrue();
    }

    @Test
    void aProjectThatSomebodyElseChangedNoLongerCountsOnceThatIsSeen() throws Exception {
        recolor(0);
        save();
        Files.write(project, ProjectFiles.encode(Document.EMPTY, new byte[0]));

        assertThat(save()).isInstanceOf(Outcome.ChangedSince.class);

        assertThat(asks()).isTrue();
    }
}
