// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.ThreadChart;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.function.Function;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

class DesignUndoTest {
    private static final List<ThreadColor> THREADS = PecPalette.threads();

    private final Queue<Runnable> waiting = new ArrayDeque<>();
    private final Path file;
    private StitchPlan source = plan(1);
    /** Whether working out a plan fails. */
    private boolean broken;
    private final DesignViewModel designs = new DesignViewModel(_ -> new DecodedDesign(source, "", List.of()),
            waiting::add, Runnable::run, this::workOut);

    DesignUndoTest() throws Exception {
        file = Files.createTempFile("undo", ".pes");
        file.toFile().deleteOnExit();
        Files.write(file, new byte[] {1});
    }

    @Test
    void everyKindOfChangeIsOneStepWithItsName() {
        open();

        designs.recolorBlock(2, THREADS.get(20));
        assertThat(undoName()).isEqualTo("Change thread");
        designs.recolorThread(0, THREADS.get(21));
        assertThat(undoName()).isEqualTo("Change threads");
        designs.applyMatch(ChartMatch.of(shown(), ThreadChart.own(THREADS.subList(30, 34))).orElseThrow());
        assertThat(undoName()).isEqualTo("Match threads");
        designs.resetColors();
        assertThat(undoName()).isEqualTo("Reset threads");
        Finding outside = PlanValidator.validate(shown(), MachineProfiles.load(MachineProfiles.DEFAULT_ID)).stream()
                .filter(finding -> finding.fix().isPresent())
                .findFirst().orElseThrow();
        designs.applyFix(outside, shown());
        assertThat(undoName()).isEqualTo("\"" + outside.fix().orElseThrow().label() + "\"");

        assertThat(undoAll()).isEqualTo(5);
        assertThat(designs.documentProperty().get().objects()).hasSize(1);
        assertThat(designs.redoNameProperty().get()).isEqualTo("Change thread");
    }

    @Property(tries = 150)
    boolean undoingAllGivesTheFirstDocumentAndRedoingAllTheLast(
            @ForAll @Size(max = 12) List<@net.jqwik.api.From("edits") Integer> edits) throws Exception {
        DesignUndoTest test = new DesignUndoTest();
        test.open();
        Document first = test.designs.documentProperty().get();
        StitchPlan firstPlan = test.shown();
        edits.forEach(test::edit);
        Document last = test.designs.documentProperty().get();
        StitchPlan lastPlan = test.shown();

        test.undoAll();
        boolean back = test.designs.documentProperty().get().equals(first) && test.shown().equals(firstPlan);
        while (test.designs.redoNameProperty().get() != null) {
            test.designs.redo();
        }
        return back && test.designs.documentProperty().get().equals(last) && test.shown().equals(lastPlan);
    }

    /**
     * Changes, undo, redo and calculations in any order, with large designs that are worked out in the background and
     * calculations that fail. In the end the plan is the one of the document, and the steps lead where they say.
     */
    @Property(tries = 100)
    boolean documentPlanAndStepsBelongTogether(
            @ForAll @Size(max = 25) List<@net.jqwik.api.From("actions") Integer> actions) throws Exception {
        DesignUndoTest test = new DesignUndoTest();
        test.source = plan(DesignViewModel.QUICK_STITCHES / 4 + 1);
        test.open();
        Document first = test.designs.documentProperty().get();
        for (int action : actions) {
            switch (action % 6) {
                case 0 -> test.move(action / 6);
                case 1 -> test.edit(action / 6);
                case 2 -> test.designs.undo();
                case 3 -> test.designs.redo();
                case 4 -> {
                    Runnable next = test.waiting.poll();
                    if (next != null) {
                        next.run();
                    }
                }
                default -> {
                    test.broken = true;
                    test.finish();
                    test.broken = false;
                }
            }
        }
        test.finish();
        boolean right = test.designs.planIsCurrent()
                && test.shown().equals(PlanChain.run(test.designs.documentProperty().get()).plan());
        test.undoAll();
        test.finish();
        return right && test.designs.documentProperty().get().equals(first);
    }

    @Provide
    Arbitrary<Integer> edits() {
        return Arbitraries.integers().between(0, 99);
    }

    @Provide
    Arbitrary<Integer> actions() {
        return Arbitraries.integers().between(0, 599);
    }

    @Test
    void aNewChangeAfterAnUndoDropsTheUndoneSteps() {
        open();
        designs.recolorBlock(0, THREADS.get(20));
        designs.undo();

        designs.recolorBlock(1, THREADS.get(21));

        assertThat(designs.redoNameProperty().get()).isNull();
        designs.redo();
        assertThat(undoAll()).isEqualTo(1);
    }

    @Test
    void aChangeThatChangesNothingIsNoStep() {
        open();

        designs.resetColors();
        designs.recolorBlock(0, shown().blocks().getFirst().thread());

        assertThat(undoName()).isNull();
    }

    @Test
    void openingAnotherDesignEmptiesTheHistory() {
        open();
        designs.recolorBlock(0, THREADS.get(20));
        designs.recolorBlock(1, THREADS.get(20));
        designs.undo();
        designs.askBeforeDiscarding(_ -> true);

        open();

        assertThat(undoName()).isNull();
        assertThat(designs.redoNameProperty().get()).isNull();
    }

    @Test
    void aChangeThatFailsInTheBackgroundLeavesNoStepAndKeepsTheUndoneOnes() {
        openLarge();
        move(1);
        finish();
        move(2);
        finish();
        designs.undo();
        finish();

        broken = true;
        move(3);
        finish();

        assertThat(designs.redoNameProperty().get()).isEqualTo("Move");
        assertThat(left()).isEqualTo(1);
        broken = false;
        designs.redo();
        finish();
        assertThat(left()).isEqualTo(2);
    }

    @Test
    void anUndoThatFailsCanBeTriedAgain() {
        openLarge();
        move(1);
        finish();
        move(2);
        finish();

        broken = true;
        designs.undo();
        finish();

        assertThat(left()).isEqualTo(2);
        assertThat(designs.redoNameProperty().get()).isNull();
        broken = false;
        designs.undo();
        finish();
        assertThat(left()).isEqualTo(1);
    }

    @Test
    void manyQuickStepsEndWithThePlanOfTheLastOneWhateverOrderTheResultsComeIn() {
        openLarge();
        move(1);
        move(2);
        move(3);
        List<Runnable> late = new ArrayList<>(waiting);
        waiting.clear();

        designs.undo();
        designs.undo();
        designs.redo();
        finish();
        late.forEach(Runnable::run);

        assertThat(left()).isEqualTo(2);
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(designs.workingProperty().get()).isFalse();
    }

    @Test
    void undoingBackToTheShownDocumentNeedsNoCalculation() {
        openLarge();
        move(1);
        finish();
        StitchPlan moved = shown();
        move(2);

        designs.undo();

        assertThat(shown()).isSameAs(moved);
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(designs.workingProperty().get()).isFalse();
    }

    @Test
    void theSelectionStaysOnTheSamePartOrOnNothing() {
        source = new StitchPlan(List.of(block(1, 0, 3), new StitchBlock(THREADS.get(2), List.of()), block(3, 6, 3)));
        open();
        Finding empty = PlanValidator.validate(shown(), MachineProfiles.load(MachineProfiles.DEFAULT_ID)).stream()
                .filter(finding -> finding.code().equals("EMPTY_BLOCK"))
                .findFirst().orElseThrow();
        designs.select(2);

        designs.applyFix(empty, shown());
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(1);
        designs.undo();
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(2);
        designs.select(1);
        designs.redo();
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(DesignViewModel.NO_BLOCK);
    }

    @Test
    void aGestureIsOneStep() {
        open();
        DesignViewModel.Gesture drag = designs.beginGesture("Move");
        drag.change(moved(1));
        drag.change(moved(2));
        drag.end();
        drag.change(moved(5));

        assertThat(left()).isEqualTo(2);
        assertThat(undoAll()).isEqualTo(1);
        assertThat(left()).isZero();
    }

    @Test
    void aCancelledGestureLeavesNoStepAndKeepsTheUndoneOnes() {
        openLarge();
        move(1);
        finish();
        designs.undo();
        DesignViewModel.Gesture drag = designs.beginGesture("Move");
        drag.change(moved(2));
        drag.change(moved(3));

        drag.cancel();
        finish();

        assertThat(left()).isZero();
        assertThat(undoName()).isNull();
        assertThat(designs.redoNameProperty().get()).isEqualTo("Move");
    }

    @Test
    void aGestureThatEndsWhereItBeganIsNoStep() {
        open();
        DesignViewModel.Gesture drag = designs.beginGesture("Move");
        drag.change(moved(2));
        drag.change(moved(0));
        drag.end();

        assertThat(undoName()).isNull();
    }

    @Test
    void aGestureThatIsNeverEndedIsOverAtTheNextChangeOrUndo() {
        open();
        DesignViewModel.Gesture lost = designs.beginGesture("Move");
        lost.change(moved(1));
        designs.recolorBlock(0, THREADS.get(20));
        assertThat(lost.change(moved(4))).isFalse();
        lost.cancel();

        assertThat(undoAll()).isEqualTo(2);

        DesignViewModel.Gesture other = designs.beginGesture("Move");
        other.change(moved(1));
        designs.undo();
        assertThat(other.change(moved(4))).isFalse();
        assertThat(left()).isZero();
    }

    @Test
    void aGestureDoesntBringBackAChangeThatFailedAfterItBegan() {
        openLarge();
        move(1);
        DesignViewModel.Gesture drag = designs.beginGesture("Drag");
        broken = true;
        finish();
        broken = false;

        drag.change(moved(2));
        finish();
        drag.cancel();
        finish();

        assertThat(left()).isZero();
        assertThat(undoName()).isNull();
        DesignViewModel.Gesture again = designs.beginGesture("Drag");
        again.change(moved(3));
        finish();
        assertThat(undoAll()).isEqualTo(1);
        assertThat(left()).isZero();
    }

    @Test
    void aGestureStartsFromWhatIsLeftWhenSeveralChangesFail() {
        openLarge();
        move(1);
        move(2);
        DesignViewModel.Gesture drag = designs.beginGesture("Drag");
        drag.change(moved(3));
        broken = true;
        finish();
        broken = false;

        drag.cancel();
        finish();

        assertThat(left()).isZero();
        assertThat(undoName()).isNull();
    }

    @Test
    void undoingBackToWhatWasSavedAsksNothingAndOneStepFurtherAsksAgain() {
        open();
        designs.recolorBlock(0, THREADS.get(20));
        designs.recolorBlock(1, THREADS.get(21));
        designs.saved(shown(), true, null);
        designs.recolorBlock(2, THREADS.get(22));
        assertThat(designs.unsavedChanges()).isPresent();

        designs.undo();
        assertThat(designs.unsavedChanges()).isEmpty();
        designs.undo();
        assertThat(designs.unsavedChanges()).isPresent();
        designs.undo();
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aDocumentThatWasSavedAsAWholeHasNoUnsavedChanges() {
        open();
        designs.recolorBlock(0, THREADS.get(20));

        designs.markSaved(designs.documentProperty().get());
        assertThat(designs.unsavedChanges()).isEmpty();
        designs.recolorBlock(1, THREADS.get(21));
        assertThat(designs.unsavedChanges()).isPresent();
        designs.undo();
        assertThat(designs.unsavedChanges()).isEmpty();
        designs.undo();
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void fiveHundredStepsOfADesignWith100000StitchesAreAllKept() {
        source = plan(25_000);
        open();
        Document first = designs.documentProperty().get();

        for (int i = 0; i < 500; i++) {
            designs.recolorBlock(i % 4, THREADS.get(10 + i % 7));
        }
        Document last = designs.documentProperty().get();

        assertThat(undoAll()).isEqualTo(500);
        assertThat(designs.documentProperty().get()).isEqualTo(first);
        while (designs.redoNameProperty().get() != null) {
            designs.redo();
        }
        assertThat(designs.documentProperty().get()).isEqualTo(last);
    }

    private Stitched workOut(Document document) {
        if (broken) {
            throw new IllegalStateException("on purpose");
        }
        return PlanChain.run(document);
    }

    /** Recolors a part, recolors all with its thread, or resets. */
    private void edit(int edit) {
        switch (edit % 3) {
            case 0 -> designs.recolorBlock(edit % 4, THREADS.get(edit % 9));
            case 1 -> designs.recolorThread(edit % 4, THREADS.get(edit % 7));
            default -> designs.resetColors();
        }
    }

    private void open() {
        designs.open(file);
        finish();
    }

    private void openLarge() {
        source = plan(DesignViewModel.QUICK_STITCHES / 4 + 1);
        open();
    }

    private void finish() {
        while (!waiting.isEmpty()) {
            waiting.remove().run();
        }
    }

    /** The document with its design moved this far to the right. */
    private Document moved(int millimeters) {
        Document document = designs.documentProperty().get();
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();
        Transform transform = new Transform(millimeters * 1000L, 0, 0, false, 1);
        return document.with(design.withTransform(millimeters == 0 ? Transform.IDENTITY : transform));
    }

    private void move(int millimeters) {
        designs.change("Move", moved(millimeters % 20));
    }

    private double left() {
        return ((ImportedDesign) designs.documentProperty().get().objects().getFirst()).transform()
                .equals(Transform.IDENTITY) ? 0 : shown().bounds().orElseThrow().minX();
    }

    private int undoAll() {
        int steps = 0;
        while (designs.undoNameProperty().get() != null) {
            designs.undo();
            finish();
            steps++;
        }
        return steps;
    }

    private String undoName() {
        return designs.undoNameProperty().get();
    }

    private StitchPlan shown() {
        return designs.planProperty().get();
    }

    /** Four blocks, far enough from the middle that a fix is offered, with this many stitches each. */
    private static StitchPlan plan(int stitches) {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            blocks.add(block(1 + i % 3, i == 0 ? 0 : 60, stitches));
        }
        return new StitchPlan(blocks);
    }

    private static StitchBlock block(int thread, double x, int stitches) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(x, 0)));
        for (int i = 0; i < stitches; i++) {
            commands.add(new Command.Stitch(new Point(x, i % 2 * 2)));
        }
        return new StitchBlock(THREADS.get(thread), commands);
    }
}
