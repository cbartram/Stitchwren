// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.function.Supplier;
import javafx.beans.InvalidationListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A plan that takes long is worked out in the background, and an older one is never taken for the newer one. */
class DesignBackgroundTest {
    private static final ThreadColor BLACK = new ThreadColor(0, "Black", "", "");

    @TempDir
    Path folder;

    private final Queue<Runnable> waiting = new ArrayDeque<>();
    private StitchPlan next;
    /** What working out the plan of {@link #asked} throws, or null. */
    private Supplier<Throwable> fault = () -> null;
    private Document asked;
    private final DesignViewModel designs = new DesignViewModel(_ -> new DecodedDesign(next, "", List.of()),
            waiting::add, Runnable::run, this::workOut);
    private Path file;

    @BeforeEach
    void setUp() throws Exception {
        file = Files.write(folder.resolve("large.pes"), new byte[] {1});
    }

    @Test
    void aSmallDesignIsMovedAtOnce() {
        open(100);

        move(1);

        assertThat(waiting).isEmpty();
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(left()).isEqualTo(1);
    }

    @Test
    void aLargeDesignIsOpenedAtOnceAndMovedInTheBackground() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        StitchPlan read = shown();

        move(1);

        assertThat(designs.workingProperty().get()).isTrue();
        assertThat(designs.planIsCurrent()).isFalse();
        assertThat(shown()).isSameAs(read);
        assertThat(designs.unsavedChanges()).isPresent();

        finish();

        assertThat(designs.workingProperty().get()).isFalse();
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(left()).isEqualTo(1);
    }

    @Test
    void anOlderPlanNeverReplacesANewerOne() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        move(1);
        Runnable older = waiting.remove();
        move(2);

        finish();
        older.run();

        assertThat(left()).isEqualTo(2);
    }

    @Test
    void goingBackToTheDesignAsOpenedDropsWhatIsBeingWorkedOut() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        StitchPlan read = shown();
        move(1);

        move(0);
        finish();

        assertThat(shown()).isSameAs(read);
        assertThat(designs.workingProperty().get()).isFalse();
    }

    @Test
    void openingAnotherDesignDropsWhatIsBeingWorkedOut() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        move(1);
        designs.askBeforeDiscarding(_ -> true);
        next = plan(3);
        designs.open(file);
        Runnable ofTheFirst = waiting.remove();
        waiting.remove().run();
        // After the answer the file is read again.
        waiting.remove().run();

        ofTheFirst.run();

        assertThat(shown().stitchCount()).isEqualTo(3);
        assertThat(designs.workingProperty().get()).isFalse();
        assertThat(designs.planIsCurrent()).isTrue();
    }

    @Test
    void nothingCanBeSavedOrFixedWhileTheShownPlanIsOlder() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        ExportViewModel export = new ExportViewModel(designs,
                new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)), new ExportSendTest.NoDrives(), Disk.system(),
                Runnable::run, Runnable::run, Runnable::run);
        export.start();
        export.select(new ExportViewModel.Destination.Folder(folder));
        assertThat(export.canSaveProperty().get()).isTrue();
        StitchPlan read = shown();

        move(-1);

        assertThat(export.canSaveProperty().get()).isFalse();
        assertThat(export.checkedPlan()).isNull();
        export.save();
        assertThat(folder.resolve("large.pes")).hasBinaryContent(new byte[] {1});

        finish();

        assertThat(export.canSaveProperty().get()).isTrue();
        assertThat(export.checkedPlan()).isSameAs(shown()).isNotEqualTo(read);

        move(-2);

        assertThat(export.canSaveProperty().get()).isFalse();
        assertThat(export.checkedPlan()).isNull();
    }

    @Test
    void theDesignAsOpenedIsCheckedAgainWhenAChangeIsTakenBackBeforeItWasThere() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        ExportViewModel export = new ExportViewModel(designs, machines, new ExportSendTest.NoDrives(), Disk.system(),
                Runnable::run, Runnable::run, Runnable::run);
        DesignFactsViewModel facts = new DesignFactsViewModel(designs, machines, Runnable::run, Runnable::run);
        export.start();
        export.select(new ExportViewModel.Destination.Folder(folder));

        for (int round = 0; round < 2; round++) {
            move(-1);

            assertThat(export.canSaveProperty().get()).isFalse();
            assertThat(facts.checkedPlanProperty().get()).isNull();

            move(0);

            assertThat(export.canSaveProperty().get()).isTrue();
            assertThat(facts.checkedPlanProperty().get()).isSameAs(shown());
        }
    }

    @Test
    void aChangeThatCannotBeWorkedOutIsTakenBack() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        StitchPlan read = shown();
        fault = () -> new IllegalStateException("broken on purpose");

        move(1);
        finish();

        assertThat(designs.problemProperty().get().title()).isEqualTo("The change couldn't be made");
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(designs.workingProperty().get()).isFalse();
        assertThat(shown()).isSameAs(read);
        assertThat(moved()).isZero();
        assertThat(designs.unsavedChanges()).isEmpty();
    }

    @Test
    void aFailureKeepsTheChangeBeforeIt() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        move(1);
        move(2);
        fault = () -> moved(asked) == 2 ? new IllegalStateException("broken on purpose") : null;

        finish();

        assertThat(left()).isEqualTo(1);
        assertThat(moved()).isEqualTo(1);
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(designs.workingProperty().get()).isFalse();
        assertThat(designs.problemProperty().get()).isNotNull();
    }

    @Test
    void theNumberOfAnObjectThatCouldNotBeAddedIsNotGivenOutAgain() {
        for (int stitches : new int[] {100, DesignViewModel.QUICK_STITCHES + 1}) {
            open(stitches);
            Document with = withAnotherObject(designs.documentProperty().get());
            fault = () -> new IllegalStateException("broken on purpose");

            designs.change("Change", with);
            finish();

            Document now = designs.documentProperty().get();
            assertThat(now.objects()).hasSize(1);
            assertThat(now.lastId()).isEqualTo(with.lastId());
            fault = () -> null;
            designs.askBeforeDiscarding(_ -> true);
        }
    }

    @Test
    void theNumberOfAnObjectThatCameAndWentIsNotGivenOutAgain() {
        open(100);
        Document with = withAnotherObject(designs.documentProperty().get());

        designs.change("Change", with.without(with.objects().getLast().id()));

        assertThat(designs.documentProperty().get().lastId()).isEqualTo(with.lastId());

        designs.change("Change", with.backTo(designs.documentProperty().get()));
        move(1);
        designs.change("Change", withAnotherObject(designs.documentProperty().get()).backTo(with));

        assertThat(designs.documentProperty().get().lastId()).isGreaterThanOrEqualTo(with.lastId());
    }

    /** With one more design, moved, so that working it out counts as work. */
    private static Document withAnotherObject(Document document) {
        ImportedDesign first = (ImportedDesign) document.objects().getFirst();
        Document with = document.add(first.file(), first.source());
        ImportedDesign added = (ImportedDesign) with.objects().getLast();
        return with.with(added.withTransform(added.transform().movedBy(1, 1)));
    }

    @Test
    void runningOutOfStackDoesNotLeaveItWorking() {
        open(DesignViewModel.QUICK_STITCHES + 1);
        fault = () -> new StackOverflowError();

        move(1);
        finish();

        assertThat(designs.workingProperty().get()).isFalse();
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(moved()).isZero();
    }

    @Test
    void aFixThatFailsAtOnceIsNotKept() {
        open(100);
        StitchPlan read = shown();
        fault = () -> new IllegalStateException("broken on purpose");
        Finding finding = new Finding(Severity.WARNING, "EMPTY_BLOCK", "Empty",
                Optional.of(Fix.of(new Correction.RemoveEmptyParts())));

        assertThat(designs.applyFix(finding, read)).isFalse();

        assertThat(designs.fixedProperty().get()).isEmpty();
        assertThat(designs.documentProperty().get().fixes()).isEmpty();
        assertThat(designs.planIsCurrent()).isTrue();
        assertThat(shown()).isSameAs(read);
        assertThat(designs.problemProperty().get()).isNotNull();
    }

    @Test
    void whoHearsOfTheNewDocumentKnowsThatThePlanIsOlder() {
        for (int stitches : new int[] {100, DesignViewModel.QUICK_STITCHES + 1}) {
            open(stitches);
            List<Boolean> current = new ArrayList<>();
            InvalidationListener listener = _ -> {
                designs.documentProperty().get();
                current.add(designs.planIsCurrent());
            };
            designs.documentProperty().addListener(listener);

            move(1);
            finish();

            assertThat(current).containsExactly(false);
            designs.documentProperty().removeListener(listener);
            designs.askBeforeDiscarding(_ -> true);
        }
    }

    @Test
    void theDocumentKeepsTheFileAsItWasRead() throws Exception {
        Path rose = folder.resolve("rose.PES");
        byte[] written = new PesCodec().write(plan(5), new WriteOptions("rose"));
        Files.write(rose, written);
        DesignViewModel fromDisk = new DesignViewModel(DesignReader.ofFiles(), Runnable::run, Runnable::run);

        fromDisk.open(rose);
        Files.write(rose, new byte[] {0});

        ImportedDesign design = (ImportedDesign) fromDisk.documentProperty().get().objects().getFirst();
        assertThat(design.file().name()).isEqualTo("rose.PES");
        assertThat(design.file().format()).isEqualTo("pes");
        assertThat(design.file().bytes()).isEqualTo(FileBytes.of(written));
        assertThat(design.source()).isEqualTo(new PesCodec().read(design.file().bytes().read()).plan());
    }

    private void open(int stitches) {
        next = plan(stitches);
        designs.open(file);
        finish();
    }

    private void finish() {
        while (!waiting.isEmpty()) {
            waiting.remove().run();
        }
    }

    /** Moves the design this far to the right of where it was read. */
    private void move(double x) {
        ImportedDesign design = (ImportedDesign) designs.documentProperty().get().objects().getFirst();
        designs.change("Change", designs.documentProperty().get()
                .with(design.withTransform(design.transform().movedTo(x, 0))));
    }

    private Stitched workOut(Document document) {
        asked = document;
        switch (fault.get()) {
            case Error error -> throw error;
            case RuntimeException failure -> throw failure;
            case null, default -> {
                return PlanChain.run(document);
            }
        }
    }

    /** How far to the right the document of the view model says the design is. */
    private double moved() {
        return moved(designs.documentProperty().get());
    }

    private static double moved(Document document) {
        return document.objects().getFirst().transform().x();
    }

    private StitchPlan shown() {
        return designs.planProperty().get();
    }

    private double left() {
        return shown().bounds().orElseThrow().minX();
    }

    private static StitchPlan plan(int stitches) {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < stitches; i++) {
            commands.add(new Command.Stitch(new Point(i % 100 * 0.5, i / 100 % 100 * 0.5)));
        }
        return new StitchPlan(List.of(new StitchBlock(BLACK, commands)));
    }
}
