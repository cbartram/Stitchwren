// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HoopViewTest {
    private static final Bounds FIELD = new Bounds(-50, -50, 50, 50);
    private static final HoopView VIEW = new HoopView(3, -7, 8);

    private static void assertSamePlace(HoopView before, HoopView after, double x, double y) {
        Point expected = before.at(x, y);
        assertThat(after.at(x, y).x()).isCloseTo(expected.x(), within(1e-9));
        assertThat(after.at(x, y).y()).isCloseTo(expected.y(), within(1e-9));
    }

    @ParameterizedTest
    @ValueSource(doubles = {1.25, 0.8, 1.0001, 7, 0.2})
    void thePointUnderTheCursorStaysWhileZooming(double factor) {
        HoopView zoomed = VIEW.zoom(factor, 211, -97, 1);

        assertThat(zoomed.scale()).isCloseTo(8 * factor, within(1e-9));
        assertSamePlace(VIEW, zoomed, 211, -97);
    }

    @ParameterizedTest
    @ValueSource(doubles = {1e6, 1e-6, Double.MAX_VALUE, Double.MIN_VALUE})
    void theScaleHasLimitsAndThePointStaysThereToo(double factor) {
        HoopView zoomed = VIEW.zoom(factor, -300, 120, HoopView.MIN_SCALE);

        assertThat(zoomed.scale()).isEqualTo(factor > 1 ? HoopView.MAX_SCALE : HoopView.MIN_SCALE);
        assertSamePlace(VIEW, zoomed, -300, 120);
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, -0.0, -1, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NaN})
    void aFactorThatIsNotAPositiveNumberChangesNothing(double factor) {
        assertThat(VIEW.zoom(factor, 10, 10, 1)).isEqualTo(VIEW);
    }

    @Test
    void aViewBeyondALimitDoesNotJumpBackToIt() {
        HoopView tiny = new HoopView(0, 0, 0.5);

        assertThat(tiny.zoom(0.8, 0, 0, 1)).isEqualTo(tiny);
        assertThat(tiny.zoom(1.2, 0, 0, 1).scale()).isEqualTo(0.6);
    }

    @Test
    void theWholeHoopFitsWithSomeRoom() {
        HoopView view = HoopView.fit(1120, 560, FIELD);

        assertThat(view.scale()).isCloseTo(5, within(1e-9));
        assertThat(view.centerX()).isZero();
        assertThat(view.centerY()).isZero();
    }

    @Test
    void theWholeDesignFitsWhenItReachesBeyondTheHoop() {
        HoopView view = HoopView.fit(1000, 1000, new Bounds(-50, -50, 150, 50));

        assertThat(view.centerX()).isEqualTo(50);
        assertThat(view.at(-500, 0).x()).isLessThan(-50);
        assertThat(view.at(500, 0).x()).isGreaterThan(150);
    }

    @Test
    void aCanvasWithoutSizeStillGivesAUsableView() {
        assertThat(HoopView.fit(0, 0, FIELD).scale()).isEqualTo(HoopView.MIN_SCALE);
    }

    @Test
    void realSizeFollowsTheScreen() {
        assertThat(HoopView.realSizeScale(127)).isCloseTo(5, within(1e-9));
        assertThat(HoopView.realSizeScale(96)).isCloseTo(96 / 25.4, within(1e-9));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, -1, 10, 10_000, Double.NaN, Double.POSITIVE_INFINITY})
    void anImpossibleScreenDensityCountsAsTheUsualOne(double dpi) {
        assertThat(HoopView.realSizeScale(dpi)).isEqualTo(HoopView.realSizeScale(96));
    }

    @Test
    void panningMovesThePictureWithTheHand() {
        HoopView moved = VIEW.pan(16, -8, FIELD);

        assertThat(moved.centerX()).isEqualTo(1);
        assertThat(moved.centerY()).isEqualTo(-6);
    }

    @Test
    void theMiddleDoesNotLeaveTheHoop() {
        HoopView moved = VIEW.pan(-1e9, 1e9, FIELD);

        assertThat(moved.centerX()).isEqualTo(50);
        assertThat(moved.centerY()).isEqualTo(-50);
        assertThat(VIEW.pan(Double.NaN, 0, FIELD)).isEqualTo(VIEW);
    }

    @Test
    void aMiddleThatZoomingLeftOutsideDoesNotJumpButCannotGoFurther() {
        HoopView outside = new HoopView(80, 0, 8);

        assertThat(outside.pan(-80, 0, FIELD).centerX()).isEqualTo(80);
        assertThat(outside.pan(80, 0, FIELD).centerX()).isEqualTo(70);
    }
}
