// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class MovesTest {
    @Property
    void theWrittenDesignMovesByTheStepsThatAreGiven(@ForAll("designs") Placed design,
            @ForAll("steps") int x, @ForAll("steps") int y) {
        Bounds before = design.bounds();

        Bounds after = design.with(Moves.by(List.of(design), x / 10.0, y / 10.0).getFirst()).bounds();

        assertThat(Math.round((after.minX() - before.minX()) * 10)).isEqualTo(x);
        assertThat(Math.round((after.maxX() - before.maxX()) * 10)).isEqualTo(x);
        assertThat(Math.round((after.minY() - before.minY()) * 10)).isEqualTo(y);
    }

    @Property
    void aSnapNeverPushesOutOfTheField(@ForAll("selections") List<Placed> selection,
            @ForAll("selections") List<Placed> others, @ForAll("moves") double x, @ForAll("moves") double y) {
        List<Transform> plain = Moves.by(selection, x, y);

        Moves.Snapped snapped = Moves.snapped(selection, x, y, others, Designs.FIELD, 5);

        for (int i = 0; i < selection.size(); i++) {
            Outline outline = selection.get(i).outline();
            if (outline.inside(plain.get(i), Designs.FIELD)) {
                assertThat(outline.inside(snapped.transforms().get(i), Designs.FIELD)).isTrue();
            }
        }
    }

    @Example
    void duringAnEvenMoveASnappedDesignNeverGoesBack() {
        List<Placed> odd = List.of(Designs.box(0, 0, 10.1, 5));
        List<Placed> even = List.of(Designs.box(0, 0, 10, 5));
        List<Placed> others = List.of(Designs.box(20, 20, 30.1, 25));

        assertNeverBack(odd, List.of(), -7, -3, 0.01, 0, 1);
        assertNeverBack(even, others, 17, 23, 0.01, 0, 1);
        assertNeverBack(odd, others, 17, 23, 0.01, 0, 2);
    }

    @Example
    void aSnapThatOneAxisCannotTakeLeavesTheOtherSnapped() {
        List<Placed> picked = List.of(Designs.box(-44.2, 47, -42.2, 48.8, -36.5, 53.6),
                Designs.box(-11.9, 32.6, 41.6, 61.2));
        List<Placed> others = List.of(Designs.box(63.2, 61.7, 90, 111.6), Designs.box(19.4, 8.8, 19.4, 8.8),
                Designs.box(-96.9, -63.7, -67.8, -42));

        for (double near : new double[] {0.5, 1, 1.5, 2, 3}) {
            assertNeverBack(picked, others, -39, -36, 0.01, -22.8, near);
        }
    }

    @Example
    void noMoveAtAllDoesNotSnap() {
        List<Placed> one = List.of(Designs.box(0.3, 0.3, 10, 5));

        Moves.Snapped snapped = Moves.snapped(one, 0, 0, List.of(), Designs.FIELD, 3);

        assertThat(snapped.transforms()).containsExactly(Transform.IDENTITY);
        assertThat(snapped.guides()).isEmpty();
    }

    private static void assertNeverBack(List<Placed> selection, List<Placed> others, double from, double to,
                                        double step, double dy, double near) {
        double last = -Double.MAX_VALUE;
        for (int i = 0; from + i * step <= to; i++) {
            double dx = from + i * step;
            double x = Moves.snapped(selection, dx, dy, others, Designs.FIELD, near).dxMm();
            assertThat(x).as("at %s", dx).isGreaterThanOrEqualTo(last);
            last = x;
        }
    }

    @Example
    void snapsToTheMiddleAndTheEdgeOfTheFieldAndToAnotherDesign() {
        List<Placed> one = List.of(Designs.rectangle(20, 10));

        Moves.Snapped middle = Moves.snapped(one, -9.2, -30, List.of(), Designs.FIELD, 1);
        assertThat(middle.dxMm()).isEqualTo(-10);
        assertThat(middle.guides()).containsExactly(new Guide(Axis.X, 0));

        assertThat(Moves.snapped(one, 29.5, -30, List.of(), Designs.FIELD, 1).dxMm()).isEqualTo(30);

        Placed other = Designs.rectangle(8, 8);
        other = other.with(other.transform().movedTo(-40, 20));
        Moves.Snapped beside = Moves.snapped(one, -31.6, 19.7, List.of(other), Designs.FIELD, 1);
        assertThat(beside.dxMm()).isEqualTo(-32);
        assertThat(beside.dyMm()).isEqualTo(20);
        assertThat(beside.guides()).contains(new Guide(Axis.X, -32), new Guide(Axis.Y, 20));

        assertThat(Moves.snapped(one, -9.2, -30, List.of(), Designs.FIELD, 0).dxMm()).isEqualTo(-9.2);
    }

    @Provide
    Arbitrary<Integer> steps() {
        return Arbitraries.integers().between(-2000, 2000);
    }

    @Provide
    Arbitrary<Double> moves() {
        return Arbitraries.doubles().between(-80, 80);
    }

    @Provide
    Arbitrary<Placed> designs() {
        return Designs.designs();
    }

    @Provide
    Arbitrary<List<Placed>> selections() {
        return Designs.selections();
    }
}
