// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class HandlesTest {
    @Property
    void scalingKeepsTheOppositeHandleAndStaysInTheLimits(@ForAll("designs") Placed design,
            @ForAll("handles") Handle handle, @ForAll("positions") double x, @ForAll("positions") double y) {
        Point from = Handles.at(design, handle, 0);
        Handle opposite = opposite(handle);

        Transform scaled = Handles.drag(design, handle, from, new Point(x, y), false, false);

        assertThat(scaled.scale()).isBetween(StartingValues.SMALLEST_SCALE, StartingValues.LARGEST_SCALE);
        assertThat(Handles.at(design.with(scaled), opposite, 0).distanceTo(Handles.at(design, opposite, 0)))
                .isLessThan(0.002);
        assertThat(scaled.milliDegrees()).isEqualTo(design.transform().milliDegrees());
        assertThat(scaled.mirrored()).isEqualTo(design.transform().mirrored());
    }

    @Property
    void draggingThereAndBackStepByStepDoesNotDrift(@ForAll("designs") Placed design,
            @ForAll("handles") Handle handle, @ForAll("positions") double x, @ForAll("positions") double y) {
        Point from = Handles.at(design, handle, 0);
        Handles.drag(design, handle, from, new Point(x, y), false, false);

        Transform back = Handles.drag(design, handle, from, from, false, false);

        assertThat(back.scale()).isCloseTo(design.transform().scale(), within(1e-9));
        assertThat(Math.abs(back.xMicrons() - design.transform().xMicrons())).isLessThanOrEqualTo(1);
        assertThat(Math.abs(back.yMicrons() - design.transform().yMicrons())).isLessThanOrEqualTo(1);
    }

    @Example
    void aCornerDraggedPastTheOtherCornerStopsAtTheSmallestScale() {
        Placed design = Designs.rectangle(20, 10);

        Transform scaled = Handles.drag(design, Handle.BOTTOM_RIGHT, new Point(20, 10), new Point(-30, -30), false,
                false);

        assertThat(scaled.scale()).isEqualTo(StartingValues.SMALLEST_SCALE);
        assertThat(Values.of(design.with(scaled), Reference.TOP_LEFT).xMm()).isCloseTo(0, within(0.001));
    }

    @Example
    void scalingAroundTheMiddleKeepsIt() {
        Placed design = Designs.rectangle(20, 10);

        Transform scaled = Handles.drag(design, Handle.RIGHT, new Point(20, 5), new Point(30, 5), true, false);

        assertThat(scaled.scale()).isCloseTo(2, within(1e-9));
        assertThat(Values.of(design.with(scaled), Reference.CENTER).xMm()).isCloseTo(10, within(0.001));
    }

    @Example
    void turningSnapsToStepsOfFifteenDegreesWhenAsked() {
        Placed design = Designs.rectangle(20, 10);
        Point from = Handles.at(design, Handle.TURN, 5);
        assertThat(from).isEqualTo(new Point(10, -5));

        assertThat(Handles.drag(design, Handle.TURN, from, new Point(20, -4), false, true).degrees()).isEqualTo(45);
        assertThat(Handles.drag(design, Handle.TURN, from, new Point(20, 5), false, false).degrees()).isEqualTo(90);
    }

    @Property
    void aClickChangesNothing(@ForAll("designs") Placed design, @ForAll Handle handle,
            @ForAll("positions") double x, @ForAll("positions") double y, @ForAll boolean aroundMiddle,
            @ForAll boolean snapTurn) {
        Point at = new Point(x, y);

        assertThat(Handles.drag(design, handle, at, at, aroundMiddle, snapTurn)).isEqualTo(design.transform());
    }

    @Example
    void aClickOnADesignAsReadOrBeyondTheLimitsChangesNothing() {
        Point at = new Point(6.867755909424121, 7.556117182265762);
        Placed read = Designs.box(-3.7, 4.2, 6.4, 11.9);
        Placed large = read.with(new Transform(0, 0, 7_000, false, 8));

        for (Placed design : List.of(read, large)) {
            for (Handle handle : Handle.values()) {
                assertThat(Handles.drag(design, handle, at, at, false, true)).isEqualTo(design.transform());
                assertThat(Handles.drag(design, handle, at, at, true, false)).isEqualTo(design.transform());
            }
        }
        assertThat(TypedValues.width(read, Reference.LEFT, Values.of(read, Reference.LEFT).widthMm()))
                .isEqualTo(Transform.IDENTITY);
        assertThat(TypedValues.width(large, Reference.LEFT, Values.of(large, Reference.LEFT).widthMm()))
                .isEqualTo(large.transform());
    }

    @Example
    void aDesignBeyondTheLimitsIsDraggedTowardsThemWithoutAJump() {
        Placed large = Designs.rectangle(10, 10);
        large = large.with(new Transform(0, 0, 0, false, 8));
        Point corner = Handles.at(large, Handle.BOTTOM_RIGHT, 0);

        Point inwards = new Point(corner.x() - 1, corner.y() - 1);
        Point outwards = new Point(corner.x() + 1, corner.y() + 1);

        assertThat(Handles.drag(large, Handle.BOTTOM_RIGHT, corner, inwards, false, false).scale()).isBetween(7.8, 7.95);
        assertThat(Handles.drag(large, Handle.BOTTOM_RIGHT, corner, outwards, false, false).scale()).isEqualTo(8);
    }

    @Provide
    Arbitrary<Handle> handles() {
        return Arbitraries.of(Handle.values()).filter(handle -> handle != Handle.TURN);
    }

    @Provide
    Arbitrary<Double> positions() {
        return Arbitraries.oneOf(Arbitraries.doubles().between(-300, 300),
                Arbitraries.of(1e308, -1e308, 0.0));
    }

    @Provide
    Arbitrary<Placed> designs() {
        return Designs.designs();
    }

    @Provide
    Arbitrary<List<Placed>> selections() {
        return Designs.selections();
    }

    private static Handle opposite(Handle handle) {
        for (Handle other : Handle.values()) {
            if (other != Handle.TURN && other.across == -handle.across && other.down == -handle.down) {
                return other;
            }
        }
        throw new IllegalStateException();
    }
}
