// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * What changed points come to in the steps of 0.1 mm that a file holds, gone through for every value of a field and
 * beyond it. Positions here are in steps.
 */
class TransformStepsTest {
    /** The field reaches 500 steps to each side. */
    private static final int FAR = 600;
    private static final int[] SCALES_IN_TENTHS = {2, 5, 10, 15, 25, 50};
    private static final int[] RIGHT_ANGLES = {0, 90_000, 180_000, 270_000};

    /** As the writers of files and the rules round, halves up. */
    private static long written(double mm) {
        return Math.round(mm * 10);
    }

    /** The scaled way, rounded halves up in whole numbers. */
    private static long scaled(int steps, int tenths) {
        return Math.floorDiv(2L * steps * tenths + 10, 20);
    }

    private static Point point(int x, int y) {
        return new Point(x / 10.0, y / 10.0);
    }

    @Test
    void rightAnglesRoundTheExactValueWhereverTheMiddleIs() {
        for (int tenths : SCALES_IN_TENTHS) {
            for (int angle : RIGHT_ANGLES) {
                for (boolean mirrored : new boolean[] {false, true}) {
                    Transform transform = new Transform(0, 0, angle, mirrored, tenths / 10.0);
                    int quarter = angle / 90_000;
                    for (int middle = -500; middle <= 500; middle += 7) {
                        Point center = point(middle, -middle);
                        for (int d = -FAR; d <= FAR; d++) {
                            Point made = transform.apply(point(middle + d, -middle + d), center);
                            int across = mirrored ? -d : d;
                            int x = quarter == 0 ? across : quarter == 1 ? -d : quarter == 2 ? -across : d;
                            int y = quarter == 0 ? d : quarter == 1 ? across : quarter == 2 ? -d : -across;
                            check(made, middle + scaled(x, tenths), -middle + scaled(y, tenths));
                        }
                    }
                }
            }
        }
    }

    @Test
    void aMoveByWholeStepsMovesEveryValueByAsMuch() {
        for (int tenths : SCALES_IN_TENTHS) {
            for (int angle : new int[] {0, 90_000, 30_000}) {
                for (boolean mirrored : new boolean[] {false, true}) {
                    Transform still = new Transform(0, 0, angle, mirrored, tenths / 10.0);
                    Point center = point(123, -45);
                    for (int d = -FAR; d <= FAR; d++) {
                        Point from = point(123 + d, -45 + d);
                        Point there = still.apply(from, center);
                        long x = written(there.x());
                        long y = written(there.y());
                        for (int move = -500; move <= 500; move++) {
                            Transform moved = new Transform(move * 100L, -move * 100L, angle, mirrored, tenths / 10.0);
                            check(moved.apply(from, center), x + move, y - move);
                        }
                    }
                }
            }
        }
    }

    @Test
    void aTurnByThirtyDegreesKeepsItsShapeUnderAMoveForEveryPoint() {
        int[] moves = {1, -3, 500, -707};
        for (int tenths : SCALES_IN_TENTHS) {
            for (boolean mirrored : new boolean[] {false, true}) {
                Transform still = new Transform(0, 0, 30_000, mirrored, tenths / 10.0);
                Point center = point(123, -45);
                for (int dx = -FAR; dx <= FAR; dx++) {
                    for (int dy = -FAR; dy <= FAR; dy++) {
                        Point from = point(123 + dx, -45 + dy);
                        Point there = still.apply(from, center);
                        int move = moves[Math.floorMod(dx + dy, moves.length)];
                        Transform moved = new Transform(move * 100L, move * 100L, 30_000, mirrored, tenths / 10.0);
                        check(moved.apply(from, center), written(there.x()) + move, written(there.y()) + move);
                    }
                }
            }
        }
    }

    /** With the point straight beside or above the middle, half of the way along one axis is a whole value again. */
    @Test
    void halfStepsOfAThirtyDegreeTurnRoundUp() {
        for (int tenths : SCALES_IN_TENTHS) {
            Transform turned = new Transform(0, 0, 30_000, false, tenths / 10.0);
            for (int d = -FAR; d <= FAR; d++) {
                Point beside = turned.apply(point(123 + d, -45), point(123, -45));
                Point above = turned.apply(point(123, -45 + d), point(123, -45));

                long half = Math.floorDiv((long) d * tenths + 10, 20);
                long minusHalf = Math.floorDiv((long) -d * tenths + 10, 20);
                assertThat(written(beside.y())).isEqualTo(-45 + half);
                assertThat(written(above.x())).isEqualTo(123 + minusHalf);
            }
        }
    }

    @Test
    void theIdentityReturnsEveryPointItself() {
        for (int x = -FAR; x <= FAR; x++) {
            Point point = point(x, -x);

            assertThat(Transform.IDENTITY.apply(point, point(123, -45))).isSameAs(point);
        }
    }

    /** Compares without building a message for each of many million values. */
    private static void check(Point made, long x, long y) {
        if (written(made.x()) != x || written(made.y()) != y) {
            assertThat(new long[] {written(made.x()), written(made.y())}).as("%s", made).containsExactly(x, y);
        }
    }
}
