// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class TypedValuesTest {
    @Property
    void aTypedPositionIsReadBackAndWritten(@ForAll("designs") Placed design, @ForAll Reference reference,
            @ForAll("lengths") double x, @ForAll("lengths") double y) {
        Placed across = design.with(TypedValues.x(List.of(design), reference, x).getFirst());
        Placed there = across.with(TypedValues.y(List.of(across), reference, y).getFirst());

        Values values = Values.of(there, reference);

        assertThat(values.xMm()).isCloseTo(x, within(0.0011));
        assertThat(values.yMm()).isCloseTo(y, within(0.0011));
        var written = reference.of(there.bounds());
        assertThat(written.x()).isCloseTo(x, within(0.1001));
        assertThat(written.y()).isCloseTo(y, within(0.1001));
    }

    @Property
    void inchesAreReadBackAsTyped(@ForAll("designs") Placed design, @ForAll("thousandths") int inches) {
        double mm = inches / 1000.0 * 25.4;

        Placed there = design.with(TypedValues.x(List.of(design), Reference.LEFT, mm).getFirst());

        assertThat(Values.of(there, Reference.LEFT).xMm()).isCloseTo(mm, within(0.0011));
    }

    @Example
    void aTypedEdgeInWholeStepsIsWrittenAtThatStep() {
        for (long seed = 0; seed < 200; seed++) {
            for (double scale : new double[] {0.2, 0.5, 1.5, 2.5, 5}) {
                for (int angle : new int[] {0, 90_000, 30_000}) {
                    Placed design = Designs.placed(seed, new Transform(0, 0, angle, seed % 2 == 0, scale));
                    List<Placed> one = List.of(design);

                    Placed left = design.with(TypedValues.x(one, Reference.LEFT, -50).getFirst());
                    Placed right = design.with(TypedValues.x(one, Reference.RIGHT, 50).getFirst());
                    Placed top = design.with(TypedValues.y(one, Reference.TOP, -50).getFirst());
                    Placed bottom = design.with(TypedValues.y(one, Reference.BOTTOM, 50).getFirst());

                    assertThat(left.bounds().minX()).isEqualTo(-50);
                    assertThat(right.bounds().maxX()).isEqualTo(50);
                    assertThat(top.bounds().minY()).isEqualTo(-50);
                    assertThat(bottom.bounds().maxY()).isEqualTo(50);
                }
            }
        }
    }

    @Property
    void aTypedSizeIsReadBackAndTheReferencePointStays(@ForAll("designs") Placed design,
            @ForAll Reference reference, @ForAll("sizes") double size, @ForAll boolean wide) {
        Values before = Values.of(design, reference);

        Transform next = wide ? TypedValues.width(design, reference, size)
                : TypedValues.height(design, reference, size);
        Values after = Values.of(design.with(next), reference);

        assertThat(next.scale()).isBetween(StartingValues.SMALLEST_SCALE, StartingValues.LARGEST_SCALE);
        if (next.scale() > StartingValues.SMALLEST_SCALE && next.scale() < StartingValues.LARGEST_SCALE) {
            assertThat(wide ? after.widthMm() : after.heightMm()).isCloseTo(size, within(1e-4));
        }
        assertThat(after.xMm()).isCloseTo(before.xMm(), within(0.151));
        assertThat(after.yMm()).isCloseTo(before.yMm(), within(0.151));
    }

    @Property
    void noNumberLeadsToAnException(@ForAll("designs") Placed design, @ForAll("wild") double value,
            @ForAll Reference reference) {
        List<Placed> one = List.of(design);
        TypedValues.x(one, reference, value);
        TypedValues.y(one, reference, value);
        TypedValues.width(design, reference, value);
        TypedValues.height(design, reference, value);
        TypedValues.scale(design, reference, value);
        TypedValues.degrees(design, value);
        Moves.by(one, value, value);
        Moves.snapped(one, value, value, one, Designs.FIELD, value);
        Handles.at(design, Handle.TURN, value);
        Density.at(value);
    }

    @Example
    void theDensityWarnsInTwoSteps() {
        assertThat(Density.at(1).level()).isEqualTo(Density.Level.FINE);
        assertThat(Density.at(0.9).level()).isEqualTo(Density.Level.FINE);
        assertThat(Density.at(1.1).level()).isEqualTo(Density.Level.FINE);
        assertThat(Density.at(0.85).level()).isEqualTo(Density.Level.WARNING);
        assertThat(Density.at(1.2).level()).isEqualTo(Density.Level.WARNING);
        assertThat(Density.at(0.7).level()).isEqualTo(Density.Level.STRONG_WARNING);
        assertThat(Density.at(1.5).level()).isEqualTo(Density.Level.STRONG_WARNING);
        assertThat(Density.at(0.75).spacingChange()).isEqualTo(-0.25);
    }

    @Example
    void theLimitsAreInsideOfThoseOfATransform() {
        assertThat(StartingValues.SMALLEST_SCALE).isGreaterThanOrEqualTo(Transform.MIN_SCALE);
        assertThat(StartingValues.LARGEST_SCALE).isLessThanOrEqualTo(Transform.MAX_SCALE);
        assertThat(StartingValues.FARTHEST_ARRANGE_MOVE_MM).isLessThanOrEqualTo(Transform.FARTHEST_MOVE_MM);
    }

    @Provide
    Arbitrary<Double> lengths() {
        return Arbitraries.integers().between(-600, 600).map(steps -> steps / 10.0);
    }

    @Provide
    Arbitrary<Integer> thousandths() {
        return Arbitraries.integers().between(-2000, 2000);
    }

    @Provide
    Arbitrary<Double> sizes() {
        return Arbitraries.integers().between(10, 900).map(steps -> steps / 10.0);
    }

    @Provide
    Arbitrary<Double> wild() {
        return Arbitraries.oneOf(Arbitraries.doubles(), Arbitraries.of(Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.MAX_VALUE, -Double.MAX_VALUE, 1e12, 0.0));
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
