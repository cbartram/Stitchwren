// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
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
        List<Transform> transforms = Align.distribute(selection, axis);
        List<Placed> spaced = placed(selection, transforms);
        List<Bounds> before = selection.stream().map(Placed::bounds).toList();
        List<Bounds> after = spaced.stream().map(Placed::bounds).toList();

        List<Bounds> lying = after.stream()
                .sorted(Comparator.<Bounds>comparingDouble(area -> low(area, axis))
                        .thenComparingDouble(area -> high(area, axis)))
                .toList();
        List<Long> gaps = new ArrayList<>();
        for (int i = 1; i < lying.size(); i++) {
            gaps.add(Math.round((low(lying.get(i), axis) - high(lying.get(i - 1), axis)) * 10));
        }
        assertThat(Collections.min(gaps)).isNotNegative();
        assertThat(Collections.max(gaps) - Collections.min(gaps)).isLessThanOrEqualTo(1);

        for (int i = 0; i < selection.size(); i++) {
            for (int j = 0; j < selection.size(); j++) {
                if (middle(before.get(i), axis) < middle(before.get(j), axis)) {
                    assertThat(middle(after.get(i), axis)).isLessThanOrEqualTo(middle(after.get(j), axis));
                }
            }
        }

        Comparator<Bounds> byMiddle = Comparator.comparingLong(area -> middle(area, axis));
        Comparator<Bounds> bySize = Comparator.comparingLong(
                area -> Math.round((high(area, axis) - low(area, axis)) * 10));
        // Designs that lie alike along the axis are told apart by where they lie the other way.
        Axis other = axis == Axis.X ? Axis.Y : Axis.X;
        Comparator<Bounds> beside = Comparator.<Bounds>comparingDouble(area -> low(area, other))
                .thenComparingDouble(area -> high(area, other));
        Bounds first = Collections.min(before, byMiddle.thenComparing(bySize.reversed()).thenComparing(beside));
        Bounds last = Collections.max(before, byMiddle.thenComparing(bySize).thenComparing(beside));
        assertThat(low(lying.getFirst(), axis)).isEqualTo(low(first, axis));
        assertThat(high(lying.getLast(), axis)).isEqualTo(high(last, axis));
        assertThat(after).contains(first, last);
        // The outer two keep their transform itself, and not only the step that it rounds to.
        for (Bounds outer : List.of(first, last)) {
            assertThat(IntStream.range(0, before.size())).anyMatch(i -> before.get(i).equals(outer)
                    && transforms.get(i).equals(selection.get(i).transform()));
        }

        assertThat(Align.distribute(spaced, axis)).isEqualTo(transforms);
        List<Placed> backwards = selection.reversed();
        assertThat(Align.canDistribute(backwards, axis)).isTrue();
        assertThat(placed(backwards, Align.distribute(backwards, axis)).stream().map(Placed::bounds).toList())
                .containsExactlyInAnyOrderElementsOf(after);
    }

    @Example
    void ofDesignsWithTheSameMiddleTheWidestIsTheOuterOne() {
        Placed narrow = Designs.box(9, 0, 11, 5);
        Placed wide = Designs.box(0, 10, 20, 15);
        Placed far = Designs.box(22, 20, 24, 25);

        for (List<Placed> designs : List.of(List.of(narrow, wide, far), List.of(wide, narrow, far))) {
            assertThat(Align.canDistribute(designs, Axis.X)).isTrue();
            List<Placed> spaced = placed(designs, Align.distribute(designs, Axis.X));

            assertThat(spaced).extracting(design -> design.bounds().minX()).containsExactlyInAnyOrder(0.0, 20.0, 22.0);
            assertThat(spaced).contains(wide, far);
        }
    }

    @Example
    void aDesignThatWouldHaveToMoveFartherThanOneMayIsNotDistributed() {
        List<Placed> designs = new ArrayList<>();
        for (double x : new double[] {2500, 2510, 2600}) {
            Placed design = Designs.box(0, 0, 5, 5);
            designs.add(design.with(design.transform().movedTo(x, 0)));
        }

        assertThat(Align.canDistribute(designs, Axis.X)).isFalse();
        assertThat(Align.distribute(designs, Axis.X)).isEqualTo(designs.stream().map(Placed::transform).toList());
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

    /** Twice the middle, in steps. */
    private static long middle(Bounds area, Axis axis) {
        return Math.round(low(area, axis) * 10) + Math.round(high(area, axis) * 10);
    }

    private static double low(Bounds area, Axis axis) {
        return axis == Axis.X ? area.minX() : area.minY();
    }

    private static double high(Bounds area, Axis axis) {
        return axis == Axis.X ? area.maxX() : area.maxY();
    }

    private static double line(Bounds area, Alignment alignment) {
        double low = alignment.axis == Axis.X ? area.minX() : area.minY();
        double high = alignment.axis == Axis.X ? area.maxX() : area.maxY();
        return alignment.side < 0 ? low : alignment.side > 0 ? high : (low + high) / 2;
    }
}
