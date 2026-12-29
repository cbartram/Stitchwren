// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Example;

class PlanChainTest {
    private static final ThreadColor RED = new ThreadColor(0xFF0000, "Red", "", "");
    private static final ThreadColor BLUE = new ThreadColor(0x0000FF, "Blue", "", "");

    @Property
    void oneDesignThatWasNotMovedGivesThePlanOfTheFile(@ForAll("plans") StitchPlan plan) {
        Stitched result = PlanChain.run(Document.EMPTY.add(file("a.pes"), plan));

        assertThat(result.plan()).isEqualTo(plan);
        assertThat(result.plan().blocks()).allMatch(block -> block.objectId().equals(new ObjectId(1)));
        assertThat(result.origins()).hasSameSizeAs(plan.blocks());
        assertThat(PlanChain.run(Document.EMPTY.add(file("a.pes"), plan))).isEqualTo(result);
    }

    @Property
    void turningFourTimesMirroringTwiceAndMovingBackGiveTheFirstPlan(@ForAll("plans") StitchPlan plan,
            @ForAll("moves") double dx, @ForAll("moves") double dy) {
        Document document = Document.EMPTY.add(file("a.pes"), plan);
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();

        Transform turned = design.transform();
        for (int i = 0; i < 4; i++) {
            turned = turned.turnedBy(90);
        }
        Transform mirrored = turned.mirroredLeftToRight().mirroredLeftToRight()
                .mirroredTopToBottom().mirroredTopToBottom();
        Transform back = mirrored.movedBy(dx, dy).movedBy(-dx, -dy);

        assertThat(PlanChain.run(document.with(design.withTransform(back))).plan()).isEqualTo(plan);
        assertThat(design.source()).isSameAs(plan);
    }

    @Example
    void movingChangesEveryNeedlePositionAndJumpsToTheStart() {
        Document document = Document.EMPTY.add(file("a.pes"), plan(RED, 1, 2));
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();

        StitchPlan moved = PlanChain.run(document.with(design.withTransform(design.transform().movedBy(5, 0)))).plan();

        assertThat(moved.blocks().getFirst().commands()).containsExactly(new Command.Jump(new Point(6, 0)),
                new Command.Stitch(new Point(6, 0)), new Command.Stitch(new Point(7, 0)));
        assertThat(design.source()).isEqualTo(plan(RED, 1, 2));
    }

    @Example
    void aChangedObjectKeepsItsTrimsJumpsAndThreadChanges() {
        StitchPlan plan = new StitchPlan(List.of(
                new StitchBlock(RED, List.of(new Command.Jump(new Point(0, 0)), new Command.Stitch(new Point(1, 0)),
                        new Command.Trim(), new Command.Jump(new Point(3, 0)), new Command.Stitch(new Point(4, 0)))),
                new StitchBlock(BLUE, List.of(new Command.Stitch(new Point(4, 2)), new Command.Trim()))));
        Document document = Document.EMPTY.add(file("a.pes"), plan);
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();

        StitchPlan turned = PlanChain.run(document.with(design.withTransform(design.transform().turnedBy(90)))).plan();

        assertThat(turned.blocks()).extracting(StitchBlock::thread).containsExactly(RED, BLUE);
        for (int i = 0; i < plan.blocks().size(); i++) {
            assertThat(turned.blocks().get(i).commands()).extracting(command -> command.getClass().getSimpleName())
                    .containsExactlyElementsOf(plan.blocks().get(i).commands().stream()
                            .map(command -> command.getClass().getSimpleName()).toList());
        }
    }

    @Example
    void anObjectThatFollowsAnotherIsReachedWithAJump() {
        Document document = Document.EMPTY.add(file("a.pes"), plan(RED, 1, 2)).add(file("b.pes"), plan(BLUE, 30, 31));

        Stitched result = PlanChain.run(document);

        assertThat(result.plan().blocks().get(1).commands()).first()
                .isEqualTo(new Command.Jump(new Point(30, 0)));
        assertThat(result.plan().blocks().get(1).objectId()).isEqualTo(new ObjectId(2));
        assertThat(result.origins().get(1)).containsExactly(new BlockRef(new ObjectId(2), 0));
    }

    @Example
    void changedThreadsStayBelowTheFixes() {
        Document document = Document.EMPTY.add(file("a.pes"), plan(RED, 1, 2)).add(file("b.pes"), plan(BLUE, 3, 4));
        ImportedDesign second = (ImportedDesign) document.objects().get(1);
        Stitched result = PlanChain.run(document.with(second.withThreads(Map.of(0, RED)))
                .withFixes(List.of(new Correction.JoinSameThread())));

        assertThat(result.plan().blocks()).hasSize(1);
        assertThat(result.plan().blocks().getFirst().objectId()).isEqualTo(ObjectId.NONE);
        assertThat(result.origins()).containsExactly(List.of(new BlockRef(new ObjectId(1), 0),
                new BlockRef(new ObjectId(2), 0)));
    }

    @Example
    void removingEmptyPartsKeepsTrackOfTheOthers() {
        StitchBlock empty = new StitchBlock(BLUE, List.of());
        StitchPlan plan = new StitchPlan(List.of(empty, plan(RED, 1, 2).blocks().getFirst()));
        Document document = Document.EMPTY.add(file("a.pes"), plan)
                .withFixes(List.of(new Correction.RemoveEmptyParts()));

        Stitched result = PlanChain.run(document);

        assertThat(result.origins()).containsExactly(List.of(new BlockRef(new ObjectId(1), 1)));
        assertThat(result.plan().blocks().getFirst().objectId()).isEqualTo(new ObjectId(1));
    }

    @Example
    void aNumberIsNeverGivenOutTwice() {
        Document two = Document.EMPTY.add(file("a.pes"), plan(RED, 1, 2)).add(file("b.pes"), plan(BLUE, 3, 4));

        Document again = two.without(new ObjectId(2)).add(file("c.pes"), plan(RED, 5, 6));

        assertThat(again.objects()).extracting(DesignObject::id).containsExactly(new ObjectId(1), new ObjectId(3));
        assertThatThrownBy(() -> new Document(two.objects(), List.of(), false, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Example
    void anOlderStateTakenBackDoesNotFreeItsNumbers() {
        Document one = Document.EMPTY.add(file("a.pes"), plan(RED, 1, 2));
        Document two = one.add(file("b.pes"), plan(BLUE, 3, 4));

        Document undone = two.backTo(one);

        assertThat(undone).isEqualTo(one).hasSameHashCodeAs(one);
        assertThat(undone.add(file("c.pes"), plan(RED, 5, 6)).objects()).extracting(DesignObject::id)
                .containsExactly(new ObjectId(1), new ObjectId(3));
        assertThat(undone.backTo(two).lastId()).isEqualTo(2);
    }

    @Example
    void documentsWithTheSameContentAreEqual() {
        Correction fit = new Correction.FitInField(100, 100, false);
        Document one = Document.EMPTY.add(file("a.pes"), plan(RED, 1, 2)).withFixes(List.of(fit));
        Document same = Document.EMPTY.add(file("a.pes"), plan(RED, 1, 2))
                .withFixes(List.of(new Correction.FitInField(100, 100, false)));

        assertThat(one).isEqualTo(same);
        assertThat(one).isNotEqualTo(Document.EMPTY.add(file("b.pes"), plan(RED, 1, 2)).withFixes(List.of(fit)));
    }

    @Example
    void theBytesOfAFileNeverChangeAndAreNotPrinted() {
        byte[] read = {1, 2, 3};
        FileBytes bytes = FileBytes.of(read);
        read[0] = 9;

        assertThat(bytes).isEqualTo(FileBytes.of(new byte[] {1, 2, 3})).isNotEqualTo(FileBytes.of(read));
        assertThat(bytes.read().isReadOnly()).isTrue();
        assertThat(new SourceFile("a.pes", "pes", bytes, List.of()).toString()).contains("3 bytes");
    }

    @Example
    void theFixesComeBeforeTheOrderChangesAndTheFinishingComesLast() {
        assertThat(PlanChain.STEPS).extracting(step -> step.getClass().getSimpleName())
                .containsExactly("Generate", "Correct", "Optimize", "Finish");
    }

    static SourceFile file(String name) {
        return file(name, "pes");
    }

    static SourceFile file(String name, String format) {
        return new SourceFile(name, format, FileBytes.of(new byte[] {1}), List.of());
    }

    private static StitchPlan plan(ThreadColor thread, double from, double to) {
        return new StitchPlan(List.of(new StitchBlock(thread,
                List.of(new Command.Stitch(new Point(from, 0)), new Command.Stitch(new Point(to, 0))))));
    }

    @Provide
    Arbitrary<Double> moves() {
        return Arbitraries.doubles().between(-100, 100).ofScale(6);
    }

    @Provide
    Arbitrary<StitchPlan> plans() {
        Arbitrary<Double> at = Arbitraries.doubles().between(-60, 60).ofScale(4);
        Arbitrary<Command> command = Combinators.combine(Arbitraries.integers().between(0, 5), at, at)
                .as((kind, x, y) -> switch (kind) {
                    case 0 -> new Command.Trim();
                    case 1 -> new Command.Jump(new Point(x, y));
                    default -> new Command.Stitch(new Point(x, y));
                });
        Arbitrary<StitchBlock> block = Combinators.combine(Arbitraries.of(RED, BLUE), command.list().ofMaxSize(12))
                .as((thread, commands) -> new StitchBlock(thread, new ArrayList<>(commands)));
        return block.list().ofMaxSize(4).map(StitchPlan::new);
    }
}
