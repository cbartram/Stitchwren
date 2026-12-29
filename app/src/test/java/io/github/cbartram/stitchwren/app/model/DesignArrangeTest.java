// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel.ProjectOnDisk;
import io.github.cbartram.stitchwren.app.usb.EjectResult;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignArrangeTest {
    private static final List<ThreadColor> THREADS = PecPalette.threads();
    private static final Transform MOVED = new Transform(17_300, -9_100, 0, false, 1);

    private static final String APART = "The arrangement of your designs. A file for the machine holds the stitches, "
            + "but only a project keeps the designs apart";

    @TempDir
    private Path folder;

    private final Queue<Runnable> waiting = new ArrayDeque<>();
    private boolean hold;
    /** Answers that wait here were read and aren't delivered yet. */
    private final Queue<Runnable> answers = new ArrayDeque<>();
    private boolean holdAnswers;
    /** Runs while a plan is being worked out. */
    private Runnable whileWorking = () -> { };
    private int calculations;
    private final DesignViewModel designs = new DesignViewModel(DesignReader.ofFiles(), work -> {
        if (hold) {
            waiting.add(work);
        } else {
            work.run();
        }
    }, answer -> {
        if (holdAnswers) {
            answers.add(answer);
        } else {
            answer.run();
        }
    }, this::workOut);
    private Path rose;
    private Path leaf;

    @BeforeEach
    void writeDesigns() throws Exception {
        rose = write("rose.pes", design(1, 7.3, 4.1));
        leaf = write("leaf.pes", design(2, 5.7, 9.9));
    }

    @Test
    void oneDesignThatWasNotChangedGoesOutAsTheSameBytes() throws Exception {
        for (Path file : List.of(rose, write("odd.dst", design(3, 12.1, 0.7)))) {
            designs.askBeforeDiscarding(_ -> true);
            designs.open(file);
            StitchPlan read = DesignFiles.read(file).plan();

            assertThat(shown()).isEqualTo(read);
            assertSameBytes(read);
            assertThat(designs.name()).isEqualTo(file.getFileName().toString());
            assertThat(designs.baseName()).isEqualTo(DesignFiles.baseName(file));

            designs.add(List.of(leaf));
            designs.undo();

            assertSameBytes(read);
            assertThat(designs.unsavedChanges()).isEmpty();
        }
    }

    @Test
    void addingIsOneStepThatAsksNothingAndKeepsHistoryAndProject() {
        designs.askBeforeDiscarding(_ -> {
            throw new AssertionError("Adding discards nothing");
        });
        designs.open(rose);
        designs.recolorBlock(0, THREADS.get(20));
        ProjectOnDisk project = new ProjectOnDisk(folder.resolve("p.stitchwren"), "x");
        designs.savedAsProject(project);
        Document before = document();

        designs.add(List.of(leaf, rose));

        assertThat(document().objects()).hasSize(3);
        assertThat(designs.undoNameProperty().get()).isEqualTo("Add designs");
        assertThat(designs.projectProperty().get()).isEqualTo(project);
        assertThat(designs.pickedDesignsProperty().get()).containsExactly(id(2), id(3));
        assertThat(((ImportedDesign) document().objects().get(2)).source())
                .isSameAs(((ImportedDesign) document().objects().get(0)).source());
        designs.undo();
        assertThat(document()).isEqualTo(before);
        assertThat(designs.pickedDesignsProperty().get()).isEmpty();
        assertThat(designs.undoNameProperty().get()).isEqualTo("Change thread");
        designs.redo();
        assertThat(document().objects()).hasSize(3);
        assertThat(designs.pickedDesignsProperty().get()).isEmpty();
    }

    @Test
    void aFileThatCantBeReadChangesNothingAndSaysWhy() throws Exception {
        designs.open(rose);
        Document before = document();
        Path broken = Files.write(folder.resolve("broken.pes"), new byte[] {1, 2, 3});

        designs.add(List.of(leaf, broken));

        assertThat(document()).isEqualTo(before);
        assertThat(designs.problemProperty().get().title()).isEqualTo("broken.pes can't be added");
        assertThat(designs.undoNameProperty().get()).isNull();
        assertThat(designs.loadingProperty().get()).isFalse();
    }

    @Test
    void aProjectIsOpenedAndNotAdded() throws Exception {
        designs.add(List.of(Files.write(folder.resolve("p.stitchwren"), new byte[] {1})));

        assertThat(designs.design()).isEmpty();
        assertThat(designs.problemProperty().get().detail()).contains("can't be added, only opened");
    }

    @Test
    void anAnswerThatComesAfterAnotherDesignWasOpenedIsDropped() {
        designs.open(rose);
        hold = true;
        designs.add(List.of(leaf));
        Runnable late = waiting.remove();
        hold = false;
        designs.open(leaf);

        late.run();

        assertThat(document().objects()).hasSize(1);
        assertThat(designs.name()).isEqualTo("leaf.pes");
        assertThat(designs.problemProperty().get().title()).isEqualTo("leaf.pes wasn't added");
        assertThat(designs.loadingProperty().get()).isFalse();
    }

    @Test
    void addingWhileNothingIsOpenOpensTheFirstAndAddsTheRest() {
        hold = true;
        designs.add(List.of(rose));
        designs.add(List.of(leaf));
        hold = false;
        waiting.forEach(Runnable::run);

        assertThat(designs.design().orElseThrow().name()).isEqualTo("rose.pes");
        assertThat(document().objects()).hasSize(2);
        designs.undo();
        assertThat(document().objects()).hasSize(1);
        assertThat(designs.undoNameProperty().get()).isNull();
    }

    @Test
    void theCallerCanSayWhereANewDesignGoes() {
        designs.open(rose);
        List<Integer> seen = new ArrayList<>();

        designs.add(List.of(leaf, leaf), (before, _) -> {
            seen.add(before.objects().size());
            return MOVED;
        });

        assertThat(seen).containsExactly(1, 2);
        assertThat(document().objects()).extracting(DesignObject::transform)
                .containsExactly(Transform.IDENTITY, MOVED, MOVED);
    }

    @Test
    void pickingAPartPicksItsDesignAndPickingDesignsLetsOtherPartsGo() {
        designs.open(rose);
        designs.add(List.of(leaf));
        designs.pickDesigns(List.of());

        designs.select(1);
        assertThat(designs.pickedDesignsProperty().get()).containsExactly(id(2));
        designs.togglePicked(id(1));
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(1);
        designs.togglePicked(id(2));
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(DesignViewModel.NO_BLOCK);
        assertThat(designs.pickedDesignsProperty().get()).containsExactly(id(1));
        designs.takeOut(List.of(id(1)));
        assertThat(designs.pickedDesignsProperty().get()).isEmpty();
        designs.undo();
        assertThat(designs.pickedDesignsProperty().get()).isEmpty();
    }

    @Test
    void aPartThatWasJoinedComesFromSeveralDesigns() throws Exception {
        designs.open(rose);
        designs.add(List.of(write("same.pes", design(1, 3.3, 3.1))));

        designs.setFewerThreadChanges(true);

        assertThat(shown().blocks()).hasSize(1);
        assertThat(designs.designsOf(0)).containsExactly(id(1), id(2));
        designs.select(0);
        assertThat(designs.pickedDesignsProperty().get()).containsExactly(id(1), id(2));
        designs.pickDesigns(List.of(id(2)));
        assertThat(designs.selectedBlockProperty().get()).isZero();
    }

    @Test
    void takingOutMovingAndCopyingAreStepsThatUndoGivesBackExactly() {
        designs.open(rose);
        designs.add(List.of(leaf));
        List<Document> states = new ArrayList<>(List.of(document()));

        designs.copy(List.of(id(1)), _ -> MOVED);
        states.add(document());
        assertThat(designs.pickedDesignsProperty().get()).containsExactly(id(3));
        designs.moveInOrder(id(3), 0);
        states.add(document());
        designs.transform("Align designs", Map.of(id(1), MOVED, id(2), MOVED));
        states.add(document());
        designs.takeOut(List.of(id(1), id(2)));

        for (Document state : states.reversed()) {
            designs.undo();
            assertThat(document()).isEqualTo(state);
            assertThat(shown()).isEqualTo(PlanChain.run(state).plan());
        }
    }

    @Test
    void aCancelledDragGivesBackTheExactStateAndADragBackLeavesNoStep() {
        designs.open(rose);
        designs.add(List.of(leaf));
        designs.pickDesigns(List.of());
        Document fitted = document().withFixes(List.of(new Correction.FitInField(100, 100, false)));
        designs.change("Fit", fitted);
        StitchPlan plan = shown();

        DesignViewModel.Gesture drag = designs.beginGesture("Move design");
        drag.transform(Map.of(id(2), MOVED));
        assertThat(document().fixes()).isEmpty();
        drag.cancel();
        assertThat(document()).isEqualTo(fitted);
        assertThat(shown()).isSameAs(plan);
        assertThat(designs.undoNameProperty().get()).isEqualTo("Fit");

        drag = designs.beginGesture("Move design");
        drag.transform(Map.of(id(2), MOVED));
        drag.transform(Map.of(id(2), Transform.IDENTITY));
        drag.end();
        assertThat(document()).isEqualTo(fitted);
        assertThat(designs.undoNameProperty().get()).isEqualTo("Fit");
    }

    @Test
    void changesDuringACalculationDoNotPileUpWork() throws Exception {
        designs.open(write("large.pes", design(1, DesignViewModel.QUICK_STITCHES + 1, 9.9, 9.9)));
        hold = true;
        designs.transform("Move", Map.of(id(1), MOVED));
        Runnable first = waiting.remove();
        calculations = 0;
        whileWorking = () -> {
            whileWorking = () -> { };
            for (int i = 1; i <= 50; i++) {
                designs.transform("Move", Map.of(id(1), new Transform(i * 100, 0, 0, false, 1)));
            }
            assertThat(waiting).isEmpty();
        };

        first.run();
        assertThat(designs.planIsCurrent()).isFalse();
        assertThat(waiting).hasSize(1);
        assertThat(designs.shownDocument()).isNotEqualTo(document());
        waiting.remove().run();

        assertThat(calculations).isEqualTo(2);
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(designs.shownDocument()).isEqualTo(document());
    }

    @Test
    void namesEveryWayInWhichTheDesignsChanged() {
        designs.open(rose);
        designs.add(List.of(leaf));
        assertThat(lines()).containsExactly("The designs that you added", APART);
        assertThat(designs.unsavedChanges().orElseThrow().design()).isEqualTo("rose.pes and 1 more");
        assertThat(designs.baseName()).isEqualTo("rose combined");

        designs.moveInOrder(id(2), 0);
        designs.transform("Move", Map.of(id(1), MOVED));

        assertThat(lines()).containsExactly("The designs that you added",
                "What you moved, turned, mirrored or resized", APART);
        designs.copy(List.of(id(1)));
        designs.takeOut(List.of(id(1)));
        assertThat(lines()).contains("The designs that you took out");
    }

    @Test
    void aMoveAloneHasALineOfItsOwn() {
        designs.open(rose);

        designs.transform("Move", Map.of(id(1), MOVED));

        assertThat(lines()).containsExactly("What you moved, turned, mirrored or resized");
    }

    @Test
    void warningsSayWhichDesignTheyAreAbout() throws Exception {
        Path plain = write("plain.dst", design(1, 7.3, 4.1));
        designs.open(plain);
        List<String> alone = designs.warningsProperty().get();
        assertThat(alone).isNotEmpty().allSatisfy(warning -> assertThat(warning).doesNotStartWith("plain.dst"));

        designs.add(List.of(rose));
        designs.copy(List.of(id(1)));

        assertThat(designs.warningsProperty().get()).hasSize(alone.size())
                .allSatisfy(warning -> assertThat(warning).startsWith("plain.dst: "));
        assertThat(designs.nameOf(id(3))).isEqualTo("plain.dst (2)");
        designs.takeOut(List.of(id(1), id(3)));
        assertThat(designs.warningsProperty().get()).isEmpty();
        assertThat(designs.name()).isEqualTo("rose.pes");
    }

    @Test
    void theSwitchSaysWhatItWouldSaveAndWhetherItSewsTheDesignsInAnotherOrder() throws Exception {
        ThreadOrderViewModel order = new ThreadOrderViewModel(designs, Runnable::run, Runnable::run);
        designs.open(rose);
        designs.add(List.of(leaf, write("far.pes", design(1, 3.3, 3.1))),
                (before, _) -> new Transform(before.objects().size() * 30_000L, 0, 0, false, 1));

        assertThat(document().fewerThreadChanges()).isFalse();
        assertThat(order.wouldSaveProperty().get()).isEqualTo(1);
        assertThat(order.reordersDesignsProperty().get()).isFalse();
        order.set(true);
        assertThat(order.wouldSaveProperty().get()).isZero();
        assertThat(order.reordersDesignsProperty().get()).isTrue();
        order.set(false);
        assertThat(order.reordersDesignsProperty().get()).isFalse();
    }

    /** Random steps, with plans that are worked out late. After each, a selected part has one of its designs picked. */
    @Test
    void aSelectedPartAlwaysHasOneOfItsDesignsPicked() throws Exception {
        Path red = write("red.pes", design(1, 3.3, 3.1));
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            designs.askBeforeDiscarding(_ -> true);
            hold = false;
            designs.open(red);
            for (int step = 0; step < 40; step++) {
                List<ObjectId> ids = document().objects().stream().map(DesignObject::id).toList();
                ObjectId one = ids.isEmpty() ? id(1) : ids.get(random.nextInt(ids.size()));
                switch (random.nextInt(11)) {
                    case 0 -> designs.setFewerThreadChanges(random.nextBoolean());
                    case 1 -> designs.select(random.nextInt(4) - 1);
                    case 2 -> designs.copy(List.of(one), _ -> random.nextBoolean() ? MOVED : Transform.IDENTITY);
                    case 3 -> designs.takeOut(List.of(one));
                    case 4 -> designs.togglePicked(one);
                    case 5 -> designs.undo();
                    case 6 -> designs.redo();
                    case 7 -> designs.moveInOrder(one, random.nextInt(3));
                    case 8 -> designs.pickDesigns(List.of(one));
                    case 9 -> hold = random.nextBoolean();
                    default -> {
                        if (!waiting.isEmpty()) {
                            waiting.remove().run();
                        }
                    }
                }
                int block = designs.selectedBlockProperty().get();
                if (block != DesignViewModel.NO_BLOCK) {
                    assertThat(designs.designsOf(block)).as("seed %s, step %s", seed, step)
                            .containsAnyElementsOf(designs.pickedDesignsProperty().get());
                }
            }
            while (!waiting.isEmpty()) {
                waiting.remove().run();
            }
        }
    }

    @Test
    void undoLetsAPartGoWhoseDesignIsNotPickedAnymore() {
        designs.open(rose);
        designs.setFewerThreadChanges(true);
        designs.select(0);
        designs.copy(List.of(id(1)), _ -> MOVED);
        assertThat(designs.selectedBlockProperty().get()).isZero();

        designs.undo();

        assertThat(designs.pickedDesignsProperty().get()).isEmpty();
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(DesignViewModel.NO_BLOCK);
    }

    @Test
    void aDesignThatIsAddedWhileAFileIsOpenedGoesToThatOne() {
        hold = true;
        designs.open(rose);
        designs.add(List.of(leaf));
        Runnable open = waiting.remove();
        Runnable add = waiting.remove();

        add.run();
        assertThat(designs.design()).isEmpty();
        assertThat(designs.loadingProperty().get()).isTrue();
        open.run();

        assertThat(designs.name()).isEqualTo("rose.pes and 1 more");
        assertThat(designs.loadingProperty().get()).isFalse();
        assertThat(designs.problemProperty().get()).isNull();
    }

    @Test
    void anAddForAFileThatDidNotOpenSaysSo() {
        designs.open(leaf);
        hold = true;
        designs.open(folder.resolve("gone.pes"));
        designs.add(List.of(rose));

        waiting.forEach(Runnable::run);

        assertThat(document().objects()).hasSize(1);
        assertThat(designs.problemProperty().get().title()).isEqualTo("gone.pes can't be opened");
        assertThat(designs.problemProperty().get().detail()).contains("rose.pes wasn't added");
    }

    @Test
    void anAddForAnOpenThatWasReplacedByAnotherSaysSo() {
        hold = true;
        designs.open(rose);
        designs.add(List.of(leaf));
        designs.open(leaf);

        waiting.forEach(Runnable::run);

        assertThat(document().objects()).hasSize(1);
        assertThat(designs.problemProperty().get().title()).isEqualTo("leaf.pes wasn't added");
    }

    @Test
    void anAddThatIsReadAfterAnotherDesignWasOpenedSaysSo() {
        designs.open(rose);
        hold = true;
        designs.add(List.of(leaf));
        Runnable late = waiting.remove();
        hold = false;
        designs.open(leaf);

        late.run();

        assertThat(designs.problemProperty().get().detail()).contains("another design or project was opened");
    }

    @Test
    void anAddThatIsReadDuringTheQuestionWaitsForTheAnswer() {
        for (boolean discard : List.of(false, true)) {
            designs.askBeforeDiscarding(_ -> true);
            designs.open(rose);
            designs.transform("Move", Map.of(designs.documentProperty().get().objects().getFirst().id(), MOVED));
            hold = true;
            designs.add(List.of(leaf));
            Runnable add = waiting.remove();
            hold = false;
            designs.askBeforeDiscarding(asked -> {
                add.run();
                assertThat(document().objects()).hasSize(1);
                assertThat(asked.changes()).containsExactly("What you moved, turned, mirrored or resized");
                return discard;
            });

            designs.open(leaf);

            assertThat(document().objects()).hasSize(discard ? 1 : 2);
            assertThat(designs.problemProperty().get() != null).isEqualTo(discard);
            assertThat(designs.loadingProperty().get()).isFalse();
        }
    }

    @Test
    void anAddThatIsReadWhileTheWindowAsksIsAddedAfterTheAnswer() {
        designs.open(rose);
        designs.transform("Move", Map.of(id(1), MOVED));
        hold = true;
        designs.add(List.of(leaf));
        Runnable add = waiting.remove();
        designs.askBeforeDiscarding(_ -> {
            add.run();
            assertThat(document().objects()).hasSize(1);
            return false;
        });

        assertThat(designs.mayDiscard()).isFalse();

        assertThat(document().objects()).hasSize(2);
    }

    @Test
    void aSaveForTheMachineCountsOnlyWhileThereIsOneDesign() {
        designs.open(rose);
        designs.add(List.of(leaf));

        designs.saved(shown(), true, null);

        assertThat(designs.unsavedProperty().get()).isTrue();
        assertThat(lines()).contains(APART);
        designs.takeOut(List.of(id(2)));
        assertThat(designs.unsavedChanges()).isEmpty();
        assertThat(designs.unsavedProperty().get()).isFalse();
        designs.undo();
        designs.undo();
        assertThat(designs.unsavedProperty().get()).isFalse();
        designs.transform("Move", Map.of(id(1), MOVED));
        designs.saved(shown(), true, null);
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aSaveOfSeveralDesignsSaysThatOnlyAProjectKeepsThemApart() throws Exception {
        ExportViewModel export = export();
        designs.open(rose);
        designs.add(List.of(leaf));
        export.start();
        export.select(new ExportViewModel.Destination.Folder(Files.createDirectory(folder.resolve("out"))));

        export.save();

        assertThat(export.savedProperty().get().message()).contains("Only a project keeps your designs apart");
        assertThat(designs.unsavedChanges()).isPresent();
    }

    @Test
    void aProjectThatAnotherProgramChangedIsOpenedAgainOnce() throws Exception {
        Path project = folder.resolve("p.stitchwren");
        designs.open(rose);
        Files.write(project, ProjectFiles.encode(document(), new byte[0]));
        designs.open(project);
        Files.write(project, ProjectFiles.encode(document().withTransforms(Map.of(id(1), MOVED)), new byte[0]));

        designs.open(project);

        assertThat(designs.loadingProperty().get()).isFalse();
        assertThat(document().objects().getFirst().transform()).isEqualTo(MOVED);

        designs.recolorBlock(0, THREADS.get(20));
        List<DesignViewModel.Unsaved> asked = new ArrayList<>();
        designs.askBeforeDiscarding(unsaved -> asked.add(unsaved));
        Files.write(project, ProjectFiles.encode(document().withTransforms(Map.of(id(1), Transform.IDENTITY)),
                new byte[0]));
        designs.open(project);

        assertThat(asked).hasSize(1);
        assertThat(designs.loadingProperty().get()).isFalse();
        assertThat(document().objects().getFirst().transform()).isEqualTo(Transform.IDENTITY);
    }

    @Test
    void aFileThatWasSavedOverAfterItWasReadIsReadAgain() throws Exception {
        for (boolean project : List.of(false, true)) {
            designs.askBeforeDiscarding(_ -> true);
            Path target = folder.resolve(project ? "over.stitchwren" : "over.pes");
            designs.open(leaf);
            Files.write(target, project ? ProjectFiles.encode(document(), new byte[0]) : Files.readAllBytes(leaf));
            designs.open(rose);
            designs.recolorBlock(0, THREADS.get(20));
            holdAnswers = true;
            designs.open(target);
            Runnable delivery = answers.remove();
            holdAnswers = false;

            if (project) {
                Files.write(target, ProjectFiles.encode(document(), new byte[0]));
                designs.savedAsProject(new ProjectOnDisk(target, "new"));
                designs.markSaved(document());
                designs.wrote(target);
            } else {
                Files.write(target, DesignCodecs.forFileName("over.pes").orElseThrow()
                        .write(shown(), new WriteOptions("over")));
                designs.wrote(target);
                designs.saved(shown(), true, null);
            }
            StitchPlan written = shown();
            delivery.run();

            assertThat(shown().blocks().getFirst().thread()).isEqualTo(written.blocks().getFirst().thread());
        }
    }

    @Test
    void aFileThatIsSavedOverAfterItIsShownIsUnsaved() throws Exception {
        Path target = Files.copy(leaf, folder.resolve("over.pes"));
        designs.open(target);
        StitchPlan other = design(4, 3.3, 3.1);

        designs.wrote(target);
        designs.saved(other, true, null);

        assertThat(designs.unsavedChanges()).isPresent();
        designs.open(rose);
        Path project = folder.resolve("p.stitchwren");
        Files.write(project, ProjectFiles.encode(document(), new byte[0]));
        designs.open(project);
        designs.projectOverwritten(project);
        assertThat(designs.unsavedChanges()).isPresent();
    }

    @Test
    void anOpenThatIsReadDuringTheClosingQuestionIsOpenedAfterIt() {
        designs.open(rose);
        designs.transform("Move", Map.of(id(1), MOVED));
        hold = true;
        designs.open(leaf);
        Runnable read = waiting.remove();
        List<String> asked = new ArrayList<>();
        designs.askBeforeDiscarding(unsaved -> {
            asked.add(unsaved.design());
            if (asked.size() == 1) {
                hold = false;
                read.run();
                assertThat(designs.name()).isEqualTo("rose.pes");
                return false;
            }
            return true;
        });

        assertThat(designs.mayDiscard()).isFalse();

        assertThat(asked).hasSize(2);
        assertThat(designs.name()).isEqualTo("leaf.pes");
        assertThat(designs.loadingProperty().get()).isFalse();
    }

    @Test
    void nothingIsShownAfterTheDecisionToClose() {
        designs.open(rose);
        designs.transform("Move", Map.of(id(1), MOVED));
        hold = true;
        designs.add(List.of(leaf));
        designs.open(leaf);
        Runnable add = waiting.remove();
        Runnable open = waiting.remove();
        designs.askBeforeDiscarding(_ -> {
            add.run();
            open.run();
            return true;
        });
        Document before = document();

        assertThat(designs.mayDiscard()).isTrue();

        assertThat(document()).isEqualTo(before);
        assertThat(designs.name()).isEqualTo("rose.pes");
        assertThat(designs.problemProperty().get()).isNull();
    }

    @Test
    void theMessageSaysWhatHappenedWhenTheFileThatWasAddedToDidOpen() throws Exception {
        Path oak = write("oak.pes", design(3, 3.3, 3.1));
        hold = true;
        designs.open(rose);
        designs.add(List.of(oak));
        Runnable ofRose = waiting.remove();
        Runnable ofOak = waiting.remove();
        ofRose.run();
        hold = false;
        designs.open(leaf);

        ofOak.run();

        assertThat(designs.problemProperty().get().title()).isEqualTo("oak.pes wasn't added");
        assertThat(designs.problemProperty().get().detail()).contains("another design or project was opened");
    }

    @Test
    void aLayoutNeverGetsMoreDesignsThanAProjectHolds() {
        designs.open(rose);
        designs.add(Collections.nCopies(Document.MOST_OBJECTS - 2, leaf));
        designs.copy(List.of(id(1)));
        assertThat(document().objects()).hasSize(Document.MOST_OBJECTS);

        designs.copy(List.of(id(1)));
        assertThat(designs.problemProperty().get().detail()).contains("at most 500 designs");
        designs.add(List.of(leaf));

        assertThat(designs.problemProperty().get().title()).isEqualTo("leaf.pes wasn't added");
        assertThat(document().objects()).hasSize(Document.MOST_OBJECTS);
    }

    @Test
    void theSuggestedNameOfSeveralDesignsIsNeverThatOfTheFirst() throws Exception {
        String longest = "a".repeat(64);
        designs.open(write(longest + ".pes", design(1, 7.3, 4.1)));
        ExportViewModel export = export();
        export.start();
        designs.add(List.of(leaf));

        assertThat(designs.baseName()).isEqualTo("a".repeat(55) + " combined");
        assertThat(export.fileNameProperty().get()).isEqualTo("a".repeat(55) + "_combined.pes");
    }

    @Test
    void designsAreSewnInTheOrderInWhichTheyWereAskedFor() {
        designs.open(rose);
        hold = true;
        designs.add(List.of(leaf));
        designs.add(List.of(rose));
        Runnable first = waiting.remove();
        Runnable second = waiting.remove();

        second.run();
        assertThat(document().objects()).hasSize(1);
        first.run();

        assertThat(document().objects()).extracting(object -> designs.nameOf(object.id()))
                .containsExactly("rose.pes", "leaf.pes", "rose.pes (2)");
    }

    @Test
    void warningsNameTwoDifferentFilesOfTheSameNameApart() throws Exception {
        designs.open(write("same.dst", design(1, 7.3, 4.1)));
        int each = designs.warningsProperty().get().size();

        designs.add(List.of(write("other/same.dst", design(1, 3.3, 3.1))));

        assertThat(designs.warningsProperty().get()).hasSize(2 * each)
                .anyMatch(warning -> warning.startsWith("same.dst: "))
                .anyMatch(warning -> warning.startsWith("same.dst (2): "));
    }

    @Test
    void asksBeforeItSavesOverTheFileOfAnAddedDesign() throws Exception {
        ExportViewModel export = export();
        designs.open(rose);
        designs.add(List.of(leaf));
        byte[] original = Files.readAllBytes(leaf);
        export.start();
        export.select(new ExportViewModel.Destination.Folder(folder));
        export.nameProperty().set("leaf");

        export.save();

        assertThat(export.questionProperty().get()).startsWith("leaf.pes is a file that you added.");
        assertThat(Files.readAllBytes(leaf)).isEqualTo(original);
    }

    private ExportViewModel export() {
        return new ExportViewModel(designs, new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)),
                new NoDrives(), Disk.system(), Runnable::run, Runnable::run, Runnable::run);
    }

    /** The test saves to a folder, so no drive is ever looked for. */
    private static final class NoDrives implements VolumeService {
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
    }

    private void assertSameBytes(StitchPlan read) throws Exception {
        for (String name : List.of("x.pes", "x.dst")) {
            DesignCodec codec = DesignCodecs.forFileName(name).orElseThrow();
            assertThat(codec.write(shown(), new WriteOptions("x")))
                    .isEqualTo(codec.write(read, new WriteOptions("x")));
        }
    }

    private Stitched workOut(Document document) {
        calculations++;
        whileWorking.run();
        return PlanChain.run(document);
    }

    private StitchPlan shown() {
        return designs.planProperty().get();
    }

    private Document document() {
        return designs.documentProperty().get();
    }

    private List<String> lines() {
        return designs.unsavedChanges().orElseThrow().changes();
    }

    private static ObjectId id(int number) {
        return new ObjectId(number);
    }

    private Path write(String name, StitchPlan plan) throws Exception {
        DesignCodec codec = DesignCodecs.forFileName(name).orElseThrow();
        Files.createDirectories(folder.resolve(name).getParent());
        return Files.write(folder.resolve(name), codec.write(plan, new WriteOptions("design")));
    }

    private static StitchPlan design(int thread, double width, double height) {
        return design(thread, 5, width, height);
    }

    private static StitchPlan design(int thread, int stitches, double width, double height) {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < stitches; i++) {
            commands.add(new Command.Stitch(new Point(i % 2 == 0 ? 0 : width, i % 4 < 2 ? 0 : height)));
        }
        return new StitchPlan(List.of(new StitchBlock(THREADS.get(thread), commands)));
    }
}
