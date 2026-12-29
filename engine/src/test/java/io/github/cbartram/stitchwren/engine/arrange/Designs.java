// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;

/**
 * Designs for the tests. Their width and height are odd numbers of steps, so that their middle is between two steps,
 * and their jumps can reach beyond their stitches.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Designs {
    static final Field FIELD = new Field(100, 100);

    static StitchPlan plan(long seed) {
        Random random = new Random(seed);
        int width = 2 * random.nextInt(150) + 1;
        int height = 2 * random.nextInt(150) + 1;
        int left = random.nextInt(201) - 100;
        int top = random.nextInt(201) - 100;
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(point(left - random.nextInt(2) * random.nextInt(40), top)));
        commands.add(new Command.Stitch(point(left, top + random.nextInt(height + 1))));
        commands.add(new Command.Stitch(point(left + random.nextInt(width + 1), top)));
        for (int i = random.nextInt(30); i > 0; i--) {
            commands.add(new Command.Stitch(
                    point(left + random.nextInt(width + 1), top + random.nextInt(height + 1))));
        }
        commands.add(new Command.Stitch(point(left + width, top + random.nextInt(height + 1))));
        commands.add(new Command.Stitch(point(left + random.nextInt(width + 1), top + height)));
        commands.add(new Command.Trim());
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), commands)));
    }

    static Placed placed(long seed, Transform transform) {
        return new Placed(Outline.of(plan(seed)).orElseThrow(), transform);
    }

    static Placed rectangle(double width, double height) {
        List<Command> commands = List.of(new Command.Stitch(Point.ORIGIN), new Command.Stitch(new Point(width, 0)),
                new Command.Stitch(new Point(width, height)), new Command.Stitch(new Point(0, height)));
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), commands)));
        return new Placed(Outline.of(plan).orElseThrow(), Transform.IDENTITY);
    }

    /** A design that sews the rectangle between two corners, in millimeters. */
    static Placed box(double left, double top, double right, double bottom) {
        return box(left, top, right, bottom, right, bottom);
    }

    /** The same, with a jump that reaches beyond the stitches. */
    static Placed box(double left, double top, double right, double bottom, double reachX, double reachY) {
        List<Command> commands = List.of(new Command.Stitch(new Point(left, top)),
                new Command.Stitch(new Point(right, top)), new Command.Stitch(new Point(right, bottom)),
                new Command.Stitch(new Point(left, bottom)), new Command.Jump(new Point(reachX, reachY)));
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), commands)));
        return new Placed(Outline.of(plan).orElseThrow(), Transform.IDENTITY);
    }

    static Arbitrary<Transform> transforms() {
        Arbitrary<Integer> angles = Arbitraries.oneOf(Arbitraries.of(0, 90_000, 180_000, 270_000, 30_000, 45_000),
                Arbitraries.integers().between(0, 359_999));
        Arbitrary<Double> scales = Arbitraries.oneOf(Arbitraries.of(1.0, 0.2, 0.5, 1.5, 2.0, 2.5, 5.0),
                Arbitraries.doubles().between(0.2, 3));
        Arbitrary<Long> moves = Arbitraries.longs().between(-30_000, 30_000);
        return Combinators.combine(moves, moves, angles, Arbitraries.of(false, true), scales).as(Transform::new);
    }

    static Arbitrary<Placed> designs() {
        return Combinators.combine(Arbitraries.longs(), transforms()).as(Designs::placed);
    }

    static Arbitrary<List<Placed>> selections() {
        return designs().list().ofMinSize(1).ofMaxSize(5);
    }

    private static Point point(int x, int y) {
        return new Point(x / 10.0, y / 10.0);
    }
}
