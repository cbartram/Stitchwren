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
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectViewModelTest {
    @TempDir
    Path folder;

    private DesignViewModel designs;
    private ProjectViewModel projects;
    private SettingsStore settings;
    private final List<DesignViewModel.Unsaved> questions = new ArrayList<>();
    private boolean answer;
    private Path rose;
    private Path project;

    @BeforeEach
    void open() throws Exception {
        settings = new SettingsStore(Optional.of(folder.resolve("settings")));
        start();
        rose = design("rose.pes");
        project = folder.resolve("work.stitchwren");
        designs.open(rose);
    }

    private void start() {
        designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
        designs.askBeforeDiscarding(unsaved -> {
            questions.add(unsaved);
            return answer;
        });
        projects = new ProjectViewModel(designs, settings, Disk.system(), usb(), Runnable::run, Runnable::run);
    }

    /** One drive, the folder "usb" of the test. */
    private VolumeService usb() {
        return new VolumeService() {
            @Override
            public List<Volume> drives() {
                Path path = folder.resolve("usb");
                return List.of(new Volume("1", "STICK", path, "FAT32", 1000, 1000));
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

    private Path design(String name) throws Exception {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            blocks.add(new StitchBlock(PecPalette.threads().get(i + 1), List.of(new Command.Jump(new Point(i, 0)),
                    new Command.Stitch(new Point(i, 0)), new Command.Stitch(new Point(i, 2)))));
        }
        return Files.write(folder.resolve(name),
                new PesCodec().write(new StitchPlan(blocks), new WriteOptions("test")));
    }

    private Outcome save(Path target, boolean replaceChanged) {
        List<Outcome> outcomes = new ArrayList<>();
        assertThat(projects.save(target, replaceChanged ? Set.of(Consent.REPLACE_CHANGED) : Set.of(), outcomes::add))
                .isTrue();
        return outcomes.getFirst();
    }

    private void recolor(int block, int thread) {
        designs.recolorBlock(block, PecPalette.threads().get(thread));
    }

    private Document document() {
        return designs.documentProperty().get();
    }

    @Test
    void aSavedProjectOpensAsItWasAndCountsAsSaved() {
        recolor(0, 20);
        assertThat(designs.unsavedChanges()).isPresent();
        Document saved = document();

        assertThat(save(project, false)).isInstanceOf(Outcome.Saved.class);

        assertThat(designs.unsavedChanges()).isEmpty();
        start();
        designs.open(project);
        assertThat(document()).isEqualTo(saved);
        assertThat(designs.design().orElseThrow().name()).isEqualTo("work.stitchwren");
        assertThat(designs.recoloredProperty().get()).isTrue();
        assertThat(designs.unsavedChanges()).isEmpty();
        assertThat(projects.file()).contains(project);
        assertThat(projects.suggestedName()).isEqualTo("work.stitchwren");
    }

    @Test
    void goingBackToTheDesignAsReadIsAChangeToTheProject() {
        recolor(0, 20);
        save(project, false);

        designs.resetColors();

        assertThat(designs.unsavedChanges()).isPresent();
        assertThat(designs.unsavedChanges().orElseThrow().changes())
                .containsExactly(
                        "What you changed since the project was last saved. The project doesn't have these changes");
    }

    @Test
    void anotherDesignAsksFirstAndThenHasNoProject() throws Exception {
        save(project, false);
        recolor(0, 20);

        designs.open(design("leaf.pes"));

        assertThat(questions).hasSize(1);
        // Kept, and it is still the design that was opened.
        assertThat(designs.design().orElseThrow().name()).isEqualTo("rose.pes");
        answer = true;
        designs.open(folder.resolve("leaf.pes"));
        assertThat(projects.file()).isEmpty();
    }

    @Test
    void savingWhileTheQuestionIsOpenOverTheSameProjectShowsWhatWasSaved() {
        save(project, false);
        recolor(0, 20);
        Document changed = document();
        designs.askBeforeDiscarding(_ -> save(project, false) instanceof Outcome.Saved);

        designs.open(project);

        assertThat(document()).isEqualTo(changed);
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aProjectThatSomebodyElseChangedIsNotReplacedWithoutAsking() throws Exception {
        save(project, false);
        recolor(0, 20);
        byte[] theirs = ProjectFiles.encode(Document.EMPTY, new byte[0]);
        Files.write(project, theirs);

        assertThat(save(project, false)).isInstanceOf(Outcome.ChangedSince.class);
        assertThat(project).hasBinaryContent(theirs);
        assertThat(designs.unsavedChanges()).isPresent();

        assertThat(save(project, true)).isInstanceOf(Outcome.Saved.class);
        assertThat(designs.unsavedChanges()).isEmpty();
        // What was saved last is what later saves compare with.
        recolor(1, 21);
        assertThat(save(project, false)).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void aFileThatCannotBeReadIsReplacedOnlyAfterAQuestionOfItsOwn() throws Exception {
        Files.writeString(project, "nonsense");

        assertThat(save(project, false)).isInstanceOf(Outcome.Unreadable.class);
        // Saying yes to replacing a changed project says nothing about one that can't be read.
        assertThat(save(project, true)).isInstanceOf(Outcome.Unreadable.class);
        assertThat(project).hasContent("nonsense");

        List<Outcome> outcomes = new ArrayList<>();
        projects.save(project, Set.of(Consent.REPLACE_UNREADABLE), outcomes::add);
        assertThat(outcomes.getFirst()).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void aFailedSaveLeavesTheChangesUnsaved() {
        recolor(0, 20);

        assertThat(save(folder.resolve("gone").resolve("a.stitchwren"), false)).isInstanceOf(Outcome.Failed.class);

        assertThat(designs.unsavedChanges()).isPresent();
        assertThat(projects.file()).isEmpty();
    }

    @Test
    void aDamagedOrNewerProjectLeavesTheOpenDesignAndItsFile() throws Exception {
        Files.writeString(project, "nonsense");

        designs.open(project);

        assertThat(designs.problemProperty().get().detail()).contains("isn't really a project");
        assertThat(designs.design().orElseThrow().name()).isEqualTo("rose.pes");
        assertThat(project).hasContent("nonsense");
    }

    @Test
    void aSaveForTheMachineDoesNotPutAChangeIntoTheProject() {
        save(project, false);
        recolor(0, 20);

        designs.saved(designs.planProperty().get(), true, null);
        designs.saved(designs.planProperty().get(), false, null);

        DesignViewModel.Unsaved unsaved = designs.unsavedChanges().orElseThrow();
        assertThat(unsaved.design()).isEqualTo("work.stitchwren");
        assertThat(unsaved.changes()).singleElement().asString().contains("The project doesn't have these changes");
        assertThat(designs.unsavedProperty().get()).isTrue();
    }

    @Test
    void goingBackToAStateThatOnlyTheMachineFileHoldsIsNotSaved() {
        recolor(0, 20);
        designs.saved(designs.planProperty().get(), true, null);
        recolor(1, 21);
        save(project, false);

        designs.undo();

        assertThat(designs.unsavedChanges()).isPresent();
    }

    @Test
    void theMarkFollowsWhatWouldBeLost() {
        assertThat(designs.unsavedProperty().get()).isFalse();
        recolor(0, 20);
        assertThat(designs.unsavedProperty().get()).isTrue();
        designs.saved(designs.planProperty().get(), true, null);
        assertThat(designs.unsavedProperty().get()).isFalse();
        save(project, false);
        recolor(1, 21);
        assertThat(designs.unsavedProperty().get()).isTrue();
        designs.undo();
        assertThat(designs.unsavedProperty().get()).isFalse();
    }

    @Test
    void aProjectThatWasMovedOrDeletedIsNotWrittenAgainWithoutAsking() throws Exception {
        save(project, false);
        Files.delete(project);

        assertThat(save(project, false)).isInstanceOf(Outcome.Missing.class);

        assertThat(project).doesNotExist();
        // Nothing holds the work now.
        assertThat(designs.unsavedChanges()).isPresent();
        assertThat(save(project, true)).isInstanceOf(Outcome.Saved.class);
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aNewPlaceOnAUsbDriveIsSaidBeforeAnythingIsWritten() throws Exception {
        Path stick = Files.createDirectory(folder.resolve("usb"));
        Path there = stick.resolve("work.stitchwren");

        assertThat(save(there, false)).isInstanceOf(Outcome.OnDrive.class);
        assertThat(there).doesNotExist();

        List<Outcome> outcomes = new ArrayList<>();
        projects.save(there, Set.of(Consent.ON_DRIVE), outcomes::add);
        assertThat(outcomes.getFirst()).isInstanceOf(Outcome.Saved.class);
        // Saving the same project again asks nothing.
        assertThat(save(there, false)).isInstanceOf(Outcome.Saved.class);
    }

    @Test
    void theNoticeNamesTheFileAndTheFolderAndTheFirstOneSpeaksOfTheMachine() {
        List<ProjectViewModel.Notice> notices = new ArrayList<>();
        projects.noticeProperty().addListener((_, _, notice) -> notices.add(notice));

        save(project, false);

        assertThat(notices.getFirst().saving()).isTrue();
        assertThat(notices.getLast().text()).startsWith("Saved work.stitchwren in ")
                .contains("The machine can't read a project").contains("Save or send");
        assertThat(notices.getLast().first()).isTrue();
        save(project, false);
        assertThat(notices.getLast().text()).doesNotContain("machine");
        assertThat(projects.lastFolder()).contains(folder);
    }

    @Test
    void theFolderOfTheLastProjectIsOfferedAlsoForAnotherDesign() throws Exception {
        assertThat(projects.lastFolder()).isEmpty();
        Path other = Files.createDirectory(folder.resolve("projects")).resolve("a.stitchwren");
        save(other, false);
        designs.open(rose);

        assertThat(projects.lastFolder()).contains(other.getParent());
    }

    @Test
    void aCopyGetsANameThatNoFileHas() throws Exception {
        assertThat(ProjectViewModel.copyName(project)).isEqualTo("work copy.stitchwren");
        Files.createFile(folder.resolve("work copy.stitchwren"));

        assertThat(ProjectViewModel.copyName(project)).isEqualTo("work copy 2.stitchwren");
    }

    @Test
    void everyEndWithoutASaveCanBeSaid() {
        for (Outcome outcome : List.of(new Outcome.ChangedSince(project), new Outcome.Missing(project),
                new Outcome.Unreadable(project), new Outcome.OnDrive(project))) {
            assertThat(ProjectViewModel.whyNot(outcome)).contains("work.stitchwren").endsWith("nothing was saved.");
        }
        assertThat(ProjectViewModel.whyNot(new Outcome.Failed("No room."))).isEqualTo("No room.");
    }

    @Test
    void longNamesAreCutInTheMiddle() {
        assertThat(ShortText.middle("abcdefghij", 10)).isEqualTo("abcdefghij");
        assertThat(ShortText.middle("abcdefghijk", 7)).isEqualTo("abc\u2026ijk");
        String roses = "\ud83c\udf39".repeat(10);
        assertThat(ShortText.middle(roses, 8)).isEqualTo("\ud83c\udf39\u2026\ud83c\udf39\ud83c\udf39");
    }

    @Test
    void theLastProjectsAreRememberedTheLatestFirst() {
        Path other = folder.resolve("other.stitchwren");
        save(project, false);
        save(other, false);
        designs.open(project);

        assertThat(projects.recentProperty().get()).containsExactly(project, other);
        start();
        assertThat(projects.recentProperty().get()).containsExactly(project, other);
    }

    @Test
    void theEndingIsAddedOnlyWhenItIsMissing() {
        assertThat(ProjectViewModel.withExtension(Path.of("a.pes"))).isEqualTo(Path.of("a.pes.stitchwren"));
        assertThat(ProjectViewModel.withExtension(Path.of("a.Stitchwren"))).isEqualTo(Path.of("a.Stitchwren"));
    }
}
