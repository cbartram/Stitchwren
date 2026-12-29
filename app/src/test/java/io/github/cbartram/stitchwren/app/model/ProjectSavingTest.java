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
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectSavingTest {
    @TempDir
    Path folder;

    private final Drive drive = new Drive();
    private final Queue<Runnable> later = new ArrayDeque<>();
    private Executor background = Runnable::run;
    private SettingsStore settings;
    private Path rose;
    private Path project;

    /** A start of the app. */
    private record App(DesignViewModel designs, ProjectViewModel projects) {
        Outcome save(Path file) {
            Outcome[] outcome = new Outcome[1];
            projects.save(file, Set.of(), done -> outcome[0] = done);
            return outcome[0];
        }

        Outcome save(Path file, Consent consent) {
            Outcome[] outcome = new Outcome[1];
            projects.save(file, Set.of(consent), done -> outcome[0] = done);
            return outcome[0];
        }

        void recolor(int thread) {
            designs.recolorBlock(0, PecPalette.threads().get(thread));
        }
    }

    /** The drive of this computer, on which another program can get in the way. */
    private static final class Drive implements Disk {
        private final Disk real = Disk.system();
        private Path held;
        private Path renamed;
        private Runnable beforeWrite;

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
        public void create(Path file) throws IOException {
            real.create(file);
        }

        @Override
        public void write(Path file, byte[] content) throws IOException {
            Runnable first = beforeWrite;
            beforeWrite = null;
            if (first != null) {
                first.run();
            }
            real.write(file, content);
        }

        @Override
        public void flush(Path file) throws IOException {
            real.flush(file);
        }

        @Override
        public void flushFolder(Path at) {
        }

        @Override
        public byte[] read(Path file, int limit) throws IOException {
            if (file.equals(held) && file.equals(renamed)) {
                throw new AccessDeniedException(file.toString());
            }
            return real.read(file, limit);
        }

        @Override
        public void rename(Path from, Path to) throws IOException {
            real.rename(from, to);
            renamed = to;
        }

        @Override
        public void delete(Path file) throws IOException {
            real.delete(file);
        }
    }

    @BeforeEach
    void design() throws Exception {
        settings = new SettingsStore(Optional.of(folder.resolve("settings")));
        List<StitchBlock> blocks = List.of(new StitchBlock(PecPalette.threads().get(1), List.of(
                new Command.Jump(new Point(0, 0)), new Command.Stitch(new Point(1, 0)),
                new Command.Stitch(new Point(2, 1)))));
        rose = Files.write(folder.resolve("rose.pes"),
                new PesCodec().write(new StitchPlan(blocks), new WriteOptions("rose")));
        project = folder.resolve("work.stitchwren");
    }

    private App start() {
        DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
        VolumeService none = new VolumeService() {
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
        return new App(designs, new ProjectViewModel(designs, settings, drive, none,
                task -> background.execute(task), Runnable::run));
    }

    /** A project holds the designs and no stitches, so its plan has the locks that the chain makes now. */
    @Test
    void aProjectOfSeveralDesignsOpensWithLocksAndHasNothingUnsaved() {
        App first = start();
        first.designs().open(rose);
        first.designs().add(List.of(rose));
        first.save(project);
        App second = start();

        second.designs().open(project);

        assertThat(second.designs().planProperty().get().stitchCount()).isGreaterThan(4);
        assertThat(second.designs().unsavedChanges()).isEmpty();
        assertThat(second.designs().unsavedProperty().get()).isFalse();
    }

    @Test
    void aFileThatIsHeldAfterTheSaveIsNotCalledAnotherProgramsChange() {
        App app = start();
        app.designs().open(rose);
        app.save(project);
        app.recolor(20);
        drive.renamed = null;
        drive.held = project;

        Outcome held = app.save(project);

        assertThat(((Outcome.Failed) held).message()).contains("couldn't be read back").doesNotContain("Don't sew");
        drive.held = null;
        app.recolor(21);
        assertThat(app.save(project)).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void aProjectThatStaysHeldGetsNoNewCopyAtEachSave() {
        App app = start();
        app.designs().open(rose);
        app.save(project);
        drive.held = project;
        for (int thread = 20; thread < 23; thread++) {
            app.recolor(thread);
            drive.renamed = null;
            assertThat(app.save(project)).isInstanceOf(Outcome.Failed.class);
        }

        assertThat(folder.resolve("work.stitchwren.before")).exists();
        assertThat(folder.resolve("work.stitchwren-2.before")).doesNotExist();
        drive.held = null;
        assertThat(app.save(project)).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void theSecondOfTwoStartsIsNotOverwrittenWithoutAWord() throws Exception {
        App first = start();
        first.designs().open(rose);
        first.save(project);
        App second = start();
        second.designs().open(project);
        first.recolor(20);
        second.recolor(21);
        Outcome[] other = new Outcome[1];
        drive.beforeWrite = () -> other[0] = second.save(project);

        Outcome outcome = first.save(project);

        assertThat(other[0]).isInstanceOf(Outcome.Saved.class);
        assertThat(outcome).isEqualTo(new Outcome.ChangedSince(project));
        App third = start();
        third.designs().open(project);
        assertThat(third.designs().documentProperty().get())
                .isEqualTo(second.designs().documentProperty().get());
    }

    @Test
    void aStateThatARunningSaveReplacesInTheProjectIsNotSaved() {
        App app = start();
        app.designs().open(rose);
        app.recolor(20);
        app.save(project);
        app.recolor(21);
        background = later::add;
        app.save(project);

        app.designs().undo();

        assertThat(app.designs().unsavedChanges()).isPresent();
        assertThat(app.designs().unsavedProperty().get()).isTrue();
        while (!later.isEmpty()) {
            later.remove().run();
        }
        assertThat(app.designs().unsavedChanges()).isPresent();
    }

    @Test
    void aStateThatARunningSaveForTheMachineReplacesIsNotSaved() {
        App app = start();
        app.designs().open(rose);
        app.recolor(20);
        StitchPlan first = app.designs().planProperty().get();
        app.designs().saved(first, true, null);
        assertThat(app.designs().unsavedChanges()).isEmpty();
        app.recolor(21);
        app.designs().writingForMachine(app.designs().planProperty().get());

        app.designs().undo();

        assertThat(app.designs().unsavedChanges()).isPresent();
        app.designs().writingForMachine(null);
        assertThat(app.designs().unsavedChanges()).isEmpty();
    }

    @Test
    void aProjectThatChangesWhileTheQuestionIsOpenIsAskedAboutAgain() throws Exception {
        App app = start();
        app.designs().open(rose);
        app.save(project);
        App other = start();
        other.designs().open(project);
        other.recolor(21);
        other.save(project);
        app.recolor(20);
        assertThat(app.save(project)).isEqualTo(new Outcome.ChangedSince(project));
        other.recolor(22);
        other.save(project);
        byte[] newest = Files.readAllBytes(project);

        Outcome answered = app.save(project, Consent.REPLACE_CHANGED);

        assertThat(answered).isEqualTo(new Outcome.ChangedMeanwhile(project));
        assertThat(project).hasBinaryContent(newest);
        assertThat(app.save(project, Consent.REPLACE_CHANGED)).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void aProjectThatWasDeletedAndRestoredDuringTheQuestionIsNotAskedAboutAgain() throws Exception {
        App app = start();
        app.designs().open(rose);
        app.save(project);
        byte[] saved = Files.readAllBytes(project);
        Files.delete(project);
        app.recolor(20);
        assertThat(app.save(project)).isEqualTo(new Outcome.Missing(project));
        Files.write(project, saved);

        assertThat(app.save(project, Consent.REPLACE_CHANGED)).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void aProjectThatWasChangedBackDuringTheQuestionIsNotAskedAboutAgain() throws Exception {
        App app = start();
        app.designs().open(rose);
        app.save(project);
        byte[] saved = Files.readAllBytes(project);
        Files.write(project, new byte[] {1});
        app.recolor(20);
        assertThat(app.save(project)).isEqualTo(new Outcome.ChangedSince(project));
        Files.write(project, saved);

        assertThat(app.save(project, Consent.REPLACE_CHANGED)).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void aFileThatWasNeverOpenedIsNotSaidToDifferFromWhatWasOpened() throws Exception {
        App app = start();
        app.designs().open(rose);
        Files.write(project, new byte[] {1});
        assertThat(app.save(project)).isEqualTo(new Outcome.Unreadable(project));
        Files.write(project, new byte[] {2});

        Outcome answered = app.save(project, Consent.REPLACE_UNREADABLE);

        assertThat(answered).isEqualTo(new Outcome.ChangedMeanwhile(project));
        assertThat(ProjectViewModel.whyNot(answered)).contains("changed while the question was open")
                .doesNotContain("opened");
        assertThat(project).hasBinaryContent(new byte[] {2});
    }

    @Test
    void aYesForAFileThatIsTooLargeToBeAProjectIsNotAskedForAgain() throws Exception {
        App app = start();
        app.designs().open(rose);
        try (RandomAccessFile large = new RandomAccessFile(project.toFile(), "rw")) {
            large.setLength(DesignFiles.MAX_FILE_SIZE + 1);
        }
        assertThat(app.save(project)).isEqualTo(new Outcome.Unreadable(project));

        Outcome answered = app.save(project, Consent.REPLACE_UNREADABLE);

        assertThat(((Outcome.Failed) answered).message()).contains("too large");
    }

    @Test
    void theListOfLastProjectsKeepsWhatAnotherStartAdded() {
        App first = start();
        App second = start();
        first.designs().open(rose);
        second.designs().open(rose);
        Path other = folder.resolve("other.stitchwren");

        first.save(project);
        second.save(other);

        assertThat(start().projects().recentProperty().get()).containsExactly(other, project);
    }

    @Test
    void theFolderIsLookedForInTheBackground() {
        App app = start();
        app.designs().open(rose);
        app.save(project);
        assertThat(app.projects().lastFolder()).contains(folder);
        background = later::add;

        app.projects().lastFolder();

        assertThat(later).isNotEmpty();
    }
}
