// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class AlignTest {
    @Property
    void alignedEdgesAreTheSameAndASecondTimeChangesNothing(@ForAll("selections") List<Placed> selection,
            @ForAll Alignment alignment) {
        List<Placed> once = placed(selection, Align.toEachOther(selection, alignment));

        List<Bounds> areas = once.stream().map(Placed::bounds).toList();
        double first = line(areas.getFirst(), alignment);
        double slack = alignment.side == 0 ? 0.101 : 1e-9;
        assertThat(areas).allSatisfy(area -> assertThat(line(area, alignment)).isCloseTo(first, within(slack)));
        assertThat(Align.toEachOther(once, alignment)).isEqualTo(once.stream().map(Placed::transform).toList());
    }

    @Property
    void alignedToTheFieldADesignThatFitsIsInsideOfIt(@ForAll("designs") Placed design,
            @ForAll Alignment alignment) {
        Placed centered = design.with(Align.center(List.of(design), Designs.FIELD).getFirst());
        if (!centered.inside(Designs.FIELD)) {
            return;
        }

        Placed aligned = design.with(Align.toField(List.of(centered), alignment, Designs.FIELD).getFirst());

        assertThat(aligned.inside(Designs.FIELD)).isTrue();
    }

    @Property
    void distributedDesignsHaveEqualGaps(@ForAll("selections") List<Placed> selection, @ForAll Axis axis) {
        if (!Align.canDistribute(selection, axis)) {
            assertThat(Align.distribute(selection, axis)).isEqualTo(selection.stream().map(Placed::transform).toList());
            return;
        }
        Comparator<Bounds> byMiddle = Comparator.comparingDouble(area -> middle(area, axis));
        List<Placed> sorted = selection.stream().sorted(Comparator.comparing(Placed::bounds, byMiddle)).toList();

        List<Placed> spaced = placed(sorted, Align.distribute(sorted, axis));

        List<Double> gaps = new ArrayList<>();
        for (int i = 1; i < spaced.size(); i++) {
            Bounds before = spaced.get(i - 1).bounds();
            Bounds after = spaced.get(i).bounds();
            gaps.add(axis == Axis.X ? after.minX() - before.maxX() : after.minY() - before.maxY());
        }
        assertThat(gaps.stream().mapToDouble(Double::doubleValue).max().orElseThrow()
                - gaps.stream().mapToDouble(Double::doubleValue).min().orElseThrow()).isLessThan(0.101);
        assertThat(spaced.getFirst()).isEqualTo(sorted.getFirst());
        assertThat(spaced.getLast()).isEqualTo(sorted.getLast());
        assertThat(Align.distribute(spaced, axis)).isEqualTo(spaced.stream().map(Placed::transform).toList());
    }

    @Example
    void designsThatDoNotFitSideBySideAreNotDistributed() {
        for (List<Placed> designs : List.of(
                List.of(Designs.box(0, 0, 50, 5), Designs.box(20, 10, 30, 15), Designs.box(5, 20, 35, 25)),
                List.of(Designs.box(5, 0, 45, 5), Designs.box(5, 10, 25, 15), Designs.box(5, 20, 15, 25)))) {
            assertThat(Align.canDistribute(designs, Axis.X)).isFalse();
            assertThat(Align.distribute(designs, Axis.X)).containsOnly(Transform.IDENTITY);
        }
    }

    @Property
    void centeringKeepsThePlacesAndASecondTimeChangesNothing(@ForAll("selections") List<Placed> selection) {
        List<Placed> once = placed(selection, Align.center(selection, Designs.FIELD));

        assertThat(Align.center(once, Designs.FIELD)).isEqualTo(once.stream().map(Placed::transform).toList());
        for (int i = 1; i < once.size(); i++) {
            assertThat(once.get(i).bounds().minX() - once.getFirst().bounds().minX())
                    .isCloseTo(selection.get(i).bounds().minX() - selection.getFirst().bounds().minX(), within(1e-9));
        }
    }

    @Provide
    Arbitrary<Placed> designs() {
        return Designs.designs();
    }

    @Provide
    Arbitrary<List<Placed>> selections() {
        return Designs.selections();
    }

    private static List<Placed> placed(List<Placed> designs, List<Transform> transforms) {
        List<Placed> next = new ArrayList<>();
        for (int i = 0; i < designs.size(); i++) {
            next.add(designs.get(i).with(transforms.get(i)));
        }
        return next;
    }

    private static double middle(Bounds area, Axis axis) {
        return axis == Axis.X ? area.minX() + area.maxX() : area.minY() + area.maxY();
    }

    private static double line(Bounds area, Alignment alignment) {
        double low = alignment.axis == Axis.X ? area.minX() : area.minY();
        double high = alignment.axis == Axis.X ? area.maxX() : area.maxY();
        return alignment.side < 0 ? low : alignment.side > 0 ? high : (low + high) / 2;
    }
}
