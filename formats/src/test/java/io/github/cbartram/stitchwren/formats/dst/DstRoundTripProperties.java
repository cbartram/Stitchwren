// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.dst;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/**
 * What a DST file keeps is the blocks and the places where the needle goes down. The plans here stay within that, so
 * these are left out of the comparison:
 *
 * <ul>
 * <li>thread colors, which the format doesn't hold,
 * <li>jumps and trims, because a long jump comes back with a trim and several jumps in a row come back as one,
 * <li>stitches longer than 12 mm per axis, because one over 12.1 mm is split and so adds needle positions.
 * </ul>
 */
class DstRoundTripProperties {
    /** Half of the 0.1 mm that a file can hold, plus room for floating point noise. */
    private static final double TOLERANCE = 0.05 + 1e-9;
    /** Rounded to 0.1 mm, a move of this length still fits in one record. */
    private static final double LONGEST_STITCH = 12.0;
    private static final double REACH = 100;

    @Property
    void readingBackGivesTheSameNeedlePositions(@ForAll("plans") StitchPlan plan) throws Exception {
        DstCodec codec = new DstCodec();

        DecodedDesign design = codec.read(ByteBuffer.wrap(codec.write(plan, new WriteOptions("Test"))));

        assertThat(design.warnings()).singleElement().asString().contains("thread colors");
        assertThat(design.plan().blocks()).hasSameSizeAs(plan.blocks());
        for (int i = 0; i < plan.blocks().size(); i++) {
            List<Point> expected = needlePositions(plan.blocks().get(i));
            List<Point> actual = needlePositions(design.plan().blocks().get(i));
            assertThat(actual).hasSameSizeAs(expected);
            for (int j = 0; j < expected.size(); j++) {
                assertThat(Math.abs(actual.get(j).x() - expected.get(j).x())).isLessThanOrEqualTo(TOLERANCE);
                assertThat(Math.abs(actual.get(j).y() - expected.get(j).y())).isLessThanOrEqualTo(TOLERANCE);
            }
        }
    }

    private static List<Point> needlePositions(StitchBlock block) {
        return block.commands().stream()
                .<Point>mapMulti((command, sink) -> {
                    if (command instanceof Command.Stitch(Point to)) {
                        sink.accept(to);
                    }
                })
                .toList();
    }

    /** One command before its place is known. A stitch is a move from the last place, a jump goes anywhere. */
    private sealed interface Step {
        record Sew(double dx, double dy) implements Step {
        }

        record Move(double x, double y) implements Step {
        }

        record Cut() implements Step {
        }
    }

    @Provide
    Arbitrary<StitchPlan> plans() {
        return steps().list().ofMaxSize(60).list().ofMinSize(1).ofMaxSize(12)
                .map(DstRoundTripProperties::plan)
                .filter(plan -> plan.stitchCount() > 0);
    }

    private static Arbitrary<Step> steps() {
        Arbitrary<Double> near = Arbitraries.doubles().between(-LONGEST_STITCH, LONGEST_STITCH).ofScale(4);
        Arbitrary<Double> far = Arbitraries.doubles().between(-REACH, REACH).ofScale(4);
        return Arbitraries.frequencyOf(
                Tuple.of(8, Combinators.combine(near, near).<Step>as(Step.Sew::new)),
                Tuple.of(2, Combinators.combine(far, far).<Step>as(Step.Move::new)),
                Tuple.of(1, Arbitraries.<Step>create(Step.Cut::new)));
    }

    private static StitchPlan plan(List<List<Step>> blocks) {
        List<StitchBlock> result = new ArrayList<>();
        Point at = Point.ORIGIN;
        for (List<Step> steps : blocks) {
            List<Command> commands = new ArrayList<>();
            for (Step step : steps) {
                switch (step) {
                    case Step.Sew(double dx, double dy) -> {
                        at = new Point(within(at.x() + dx), within(at.y() + dy));
                        commands.add(new Command.Stitch(at));
                    }
                    case Step.Move(double x, double y) -> {
                        at = new Point(x, y);
                        commands.add(new Command.Jump(at));
                    }
                    case Step.Cut _ -> commands.add(new Command.Trim());
                }
            }
            result.add(new StitchBlock(PecPalette.placeholder(result.size()), commands));
        }
        return new StitchPlan(result);
    }

    private static double within(double value) {
        return Math.clamp(value, -REACH, REACH);
    }
}
