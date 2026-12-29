// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class FitAndPlaceTest {
    @Property
    void fittedDesignsAreInsideAndTouchTheFieldAndKeepTheirArrangement(
            @ForAll("selections") List<Placed> selection) {
        FitToHoop.Result result = FitToHoop.fit(selection, Designs.FIELD);
        if (!result.fits()) {
            return;
        }

        List<Placed> fitted = new ArrayList<>();
        for (int i = 0; i < selection.size(); i++) {
            fitted.add(selection.get(i).with(result.transforms().get(i)));
            assertThat(fitted.get(i).inside(Designs.FIELD)).isTrue();
            assertThat(result.transforms().get(i).scale())
                    .isCloseTo(selection.get(i).transform().scale() * result.factor(), within(1e-6));
        }
        boolean limited = result.transforms().stream()
                .anyMatch(transform -> transform.scale() >= StartingValues.LARGEST_SCALE - 1e-9);
        if (!limited) {
            Bounds all = fitted.stream().map(design -> design.outline().reach(design.transform()))
                    .reduce((a, b) -> new Bounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()),
                            Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY())))
                    .orElseThrow();
            assertThat(Math.max(all.width(), all.height()))
                    .as("%s %s %s", all, result, selection.stream().map(d -> d.outline().reach(d.transform())).toList())
                    .isGreaterThan(99.6);
        }
        for (int i = 1; i < selection.size(); i++) {
            Point before = way(selection.getFirst(), selection.get(i));
            Point after = way(fitted.getFirst(), fitted.get(i));
            assertThat(after.distanceTo(new Point(before.x() * result.factor(), before.y() * result.factor())))
                    .isLessThan(0.15);
        }
    }

    @Example
    void aRectangleGrowsOrShrinksToTheFieldWidth() {
        for (double width : new double[] {40.1, 160.3}) {
            Placed design = Designs.rectangle(width, 10.1);

            FitToHoop.Result result = FitToHoop.fit(List.of(design), Designs.FIELD);

            assertThat(design.with(result.transforms().getFirst()).bounds().width()).isEqualTo(100);
        }
    }

    @Example
    void whatCannotFitStaysAsItWas() {
        Placed design = Designs.rectangle(900, 10);

        FitToHoop.Result result = FitToHoop.fit(List.of(design), Designs.FIELD);

        assertThat(result.fits()).isFalse();
        assertThat(result.transforms()).containsExactly(Transform.IDENTITY);
    }

    @Property
    void aNewDesignIsBesideTheOthersOrInTheMiddle(@ForAll("designs") Placed added,
            @ForAll("selections") List<Placed> others) {
        Placed there = added.with(FreePlace.of(added, others, Designs.FIELD));
        Transform middle = Align.center(List.of(added), Designs.FIELD).getFirst();

        if (!there.transform().equals(middle)) {
            assertThat(there.inside(Designs.FIELD)).isTrue();
            Bounds area = there.outline().reach(there.transform());
            assertThat(others).allSatisfy(other -> {
                Bounds taken = other.outline().reach(other.transform());
                assertThat(area.minX() > taken.maxX() || area.maxX() < taken.minX()
                        || area.minY() > taken.maxY() || area.maxY() < taken.minY()).isTrue();
            });
        }
    }

    @Example
    void aNewDesignGoesBesideTheOneInTheMiddle() {
        Placed first = Designs.rectangle(20, 20);
        first = first.with(Align.center(List.of(first), Designs.FIELD).getFirst());

        Placed second = Designs.rectangle(20, 20);
        Bounds area = second.with(FreePlace.of(second, List.of(first), Designs.FIELD)).bounds();

        assertThat(Math.abs(area.center().x()) + Math.abs(area.center().y())).isEqualTo(22);
    }

    @Provide
    Arbitrary<Placed> designs() {
        return Designs.designs();
    }

    @Provide
    Arbitrary<List<Placed>> selections() {
        return Designs.selections();
    }

    private static Point way(Placed one, Placed other) {
        Point a = one.transform().apply(one.outline().center(), one.outline().center());
        Point b = other.transform().apply(other.outline().center(), other.outline().center());
        return new Point(b.x() - a.x(), b.y() - a.y());
    }
}
