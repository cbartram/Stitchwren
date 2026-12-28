// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

class TransformTest {
    private static final Point CENTER = new Point(10, 20);
    private static final Point RIGHT_OF_CENTER = new Point(13, 20);
    private static final Transform SOMEWHERE = Transform.IDENTITY.movedBy(0.1, 0.2).turnedBy(17.3).scaledTo(0.95);

    @Test
    void theIdentityReturnsThePointItself() {
        Point point = new Point(-0.0, 0.1);

        assertThat(Transform.IDENTITY.apply(point, CENTER)).isSameAs(point);
    }

    @Test
    void takingAChangeBackGivesExactlyTheTransformFromBefore() {
        Transform turned = SOMEWHERE;
        for (int i = 0; i < 4; i++) {
            turned = turned.turnedBy(90);
        }

        assertThat(turned).isEqualTo(SOMEWHERE);
        assertThat(SOMEWHERE.mirroredLeftToRight().mirroredLeftToRight()).isEqualTo(SOMEWHERE);
        assertThat(SOMEWHERE.mirroredTopToBottom().mirroredTopToBottom()).isEqualTo(SOMEWHERE);
        for (double d : List.of(0.1, 0.0005, 1.0 / 3, 25.4, 1e-9)) {
            assertThat(SOMEWHERE.movedBy(d, -d).movedBy(-d, d)).isEqualTo(SOMEWHERE);
            assertThat(SOMEWHERE.turnedBy(d).turnedBy(-d)).isEqualTo(SOMEWHERE);
        }
        assertThat(SOMEWHERE.scaledTo(1.1).scaledTo(SOMEWHERE.scale())).isEqualTo(SOMEWHERE);
    }

    @Test
    void turnsClockwiseOnScreenAroundTheMiddle() {
        Transform quarter = Transform.IDENTITY.turnedBy(90);

        assertThat(quarter.apply(RIGHT_OF_CENTER, CENTER)).isEqualTo(new Point(10, 23));
        assertThat(quarter.apply(CENTER, CENTER)).isEqualTo(CENTER);
    }

    @Test
    void scalesThenMirrorsThenTurnsThenMoves() {
        Transform all = Transform.IDENTITY.turnedTo(90).scaledTo(2).movedTo(1, 1);
        Transform mirrored = new Transform(all.xMicrons(), all.yMicrons(), all.milliDegrees(), true, all.scale());

        assertThat(all.apply(RIGHT_OF_CENTER, CENTER)).isEqualTo(new Point(11, 27));
        assertThat(mirrored.apply(RIGHT_OF_CENTER, CENTER)).isEqualTo(new Point(11, 15));
    }

    @Test
    void mirroringIsAsSeenOnScreenAlsoWhenTurned() {
        Transform turned = Transform.IDENTITY.turnedTo(30);
        Point before = turned.apply(RIGHT_OF_CENTER, CENTER);

        Point across = turned.mirroredLeftToRight().apply(RIGHT_OF_CENTER, CENTER);
        Point upsideDown = turned.mirroredTopToBottom().apply(RIGHT_OF_CENTER, CENTER);

        assertThat(across.x()).isCloseTo(2 * CENTER.x() - before.x(), within(1e-9));
        assertThat(across.y()).isCloseTo(before.y(), within(1e-9));
        assertThat(upsideDown.x()).isCloseTo(before.x(), within(1e-9));
        assertThat(upsideDown.y()).isCloseTo(2 * CENTER.y() - before.y(), within(1e-9));
    }

    @Test
    void neverMakesANegativeZero() {
        Point made = Transform.IDENTITY.turnedTo(180).apply(Point.ORIGIN, Point.ORIGIN);

        assertThat(made).isEqualTo(Point.ORIGIN);
    }

    @Test
    void refusesWhatIsNoNumber() {
        assertThatThrownBy(() -> Transform.IDENTITY.scaledTo(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Transform.IDENTITY.movedBy(Double.NaN, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesASizeThatCannotBeMeant() {
        for (double scale : new double[] {0.001, 0.09, 10.1, 1e9, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThatThrownBy(() -> Transform.IDENTITY.scaledTo(scale)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(Transform.IDENTITY.scaledTo(Transform.MIN_SCALE).scaledTo(Transform.MAX_SCALE).scale())
                .isEqualTo(Transform.MAX_SCALE);
    }

    @Test
    void refusesAMoveFarOutsideAnyHoopInsteadOfWrappingAround() {
        Transform far = Transform.IDENTITY.movedTo(Transform.FARTHEST_MOVE_MM, -Transform.FARTHEST_MOVE_MM);

        for (double move : new double[] {1e300, -1e300, 1e16, Transform.FARTHEST_MOVE_MM}) {
            assertThatThrownBy(() -> far.movedBy(move, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> far.movedBy(0, -move)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Transform.IDENTITY.movedTo(1e300, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Transform(Long.MIN_VALUE, 0, 0, false, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theObjectOfABlockDoesNotCountForEquality() {
        ThreadColor black = new ThreadColor(0, "", "", "");
        StitchBlock read = new StitchBlock(black, List.of(new Command.Trim()));
        StitchBlock derived = new StitchBlock(black, new ObjectId(3), List.of(new Command.Trim()));

        assertThat(derived).isEqualTo(read).hasSameHashCodeAs(read);
        assertThat(derived.withCommands(List.of()).objectId()).isEqualTo(new ObjectId(3));
        assertThat(derived.withThread(black).objectId()).isEqualTo(new ObjectId(3));
    }
}
