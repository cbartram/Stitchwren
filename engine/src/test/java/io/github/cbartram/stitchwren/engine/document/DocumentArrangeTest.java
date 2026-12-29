// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.List;
import java.util.Map;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

class DocumentArrangeTest {
    private static final ThreadColor RED = new ThreadColor(0xCC0000, "Red", "", "1");
    private static final Correction FIT = new Correction.FitInField(100, 100, false);
    private static final Correction JOIN = new Correction.JoinSameThread();
    private static final Correction SPLIT = new Correction.SplitLongStitches();
    private static final Transform MOVED = new Transform(7_300, -4_100, 0, false, 1);

    @Test
    void aDesignThatComesTakesTheFittingAndTheJoiningAway() {
        Document fixed = two().withFixes(List.of(FIT, JOIN, SPLIT));

        assertThat(fixed.add(file("c"), plan()).fixes()).containsExactly(SPLIT);
        assertThat(fixed.copy(new ObjectId(1)).fixes()).containsExactly(SPLIT);
    }

    @Test
    void aDesignThatGoesOrChangesItsPlaceTakesTheFittingAway() {
        Document fixed = two().withFixes(List.of(FIT, JOIN, SPLIT));

        assertThat(fixed.without(new ObjectId(1)).fixes()).containsExactly(SPLIT);
        assertThat(fixed.withTransforms(Map.of(new ObjectId(2), MOVED)).fixes()).containsExactly(JOIN, SPLIT);
        assertThat(fixed.moved(new ObjectId(2), 0).fixes()).containsExactly(FIT, SPLIT);
    }

    @Test
    void changingNothingKeepsEveryFix() {
        Document fixed = two().withFixes(List.of(FIT, JOIN));

        assertThat(fixed.without(new ObjectId(9))).isSameAs(fixed);
        assertThat(fixed.copy(new ObjectId(9))).isSameAs(fixed);
        assertThat(fixed.moved(new ObjectId(2), 7)).isSameAs(fixed);
        assertThat(fixed.moved(new ObjectId(9), 0)).isSameAs(fixed);
        assertThat(fixed.withTransforms(Map.of(new ObjectId(1), Transform.IDENTITY))).isEqualTo(fixed);
    }

    @Test
    void aCopyHasTheFileTheThreadsAndTheTransformUnderANewNumber() {
        Document document = two();
        ImportedDesign first = design(document, 0);
        document = document.with(first.withThreads(Map.of(0, RED)).withTransform(MOVED));

        Document copied = document.copy(new ObjectId(1));

        ImportedDesign original = design(copied, 0);
        ImportedDesign copy = design(copied, 2);
        assertThat(copy.id()).isEqualTo(new ObjectId(3));
        assertThat(copy.file()).isSameAs(original.file());
        assertThat(copy.source()).isSameAs(original.source());
        assertThat(copy.threads()).isEqualTo(original.threads());
        assertThat(copy.transform()).isEqualTo(MOVED);
    }

    @Test
    void manyTransformsChangeAtOnce() {
        Document document = two().withTransforms(Map.of(new ObjectId(1), MOVED, new ObjectId(2), MOVED,
                new ObjectId(8), MOVED));

        assertThat(document.objects()).extracting(DesignObject::transform).containsExactly(MOVED, MOVED);
    }

    @Property
    boolean movingKeepsEveryDesignAndPutsOneInItsPlace(@ForAll @Size(min = 1, max = 4) List<@IntRange(min = 1,
            max = 4) Integer> ids, @ForAll @IntRange(min = -2, max = 6) int place) {
        Document document = two().add(file("c"), plan()).add(file("d"), plan());
        ObjectId id = new ObjectId(ids.getFirst());

        Document moved = document.moved(id, place);

        return moved.objects().containsAll(document.objects()) && moved.objects().size() == 4
                && moved.objects().get(Math.clamp(place, 0, 3)).id().equals(id);
    }

    private static Document two() {
        return Document.EMPTY.add(file("a"), plan()).add(file("b"), plan());
    }

    private static ImportedDesign design(Document document, int place) {
        return (ImportedDesign) document.objects().get(place);
    }

    private static SourceFile file(String name) {
        return new SourceFile(name + ".pes", "pes", FileBytes.of(name.getBytes()), List.of());
    }

    private static StitchPlan plan() {
        return new StitchPlan(List.of(new StitchBlock(RED, List.of(
                new Command.Stitch(new Point(0, 0)), new Command.Stitch(new Point(3.7, 1.1))))));
    }
}
