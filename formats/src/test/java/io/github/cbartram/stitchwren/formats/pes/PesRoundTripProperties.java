// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

class PesRoundTripProperties {
    /** Half of the 0.1 mm that a file can hold, plus room for floating point noise. */
    private static final double TOLERANCE = 0.05 + 1e-9;

    @Property
    void readingBackGivesTheSamePlan(@ForAll("plans") StitchPlan plan, @ForAll PesForm form) throws Exception {
        PesCodec codec = new PesCodec(form);

        DecodedDesign design = codec.read(ByteBuffer.wrap(codec.write(plan, new WriteOptions("Test"))));

        assertThat(design.warnings()).isEmpty();
        assertThat(design.plan().blocks()).hasSameSizeAs(plan.blocks());
        for (int i = 0; i < plan.blocks().size(); i++) {
            assertSame(design.plan().blocks().get(i), plan.blocks().get(i));
        }
    }

    @Property
    void writingWhatWasReadChangesNothing(@ForAll("plans") StitchPlan plan) throws Exception {
        PesCodec codec = new PesCodec();
        byte[] first = codec.write(plan, new WriteOptions("Test"));

        byte[] second = codec.write(codec.read(ByteBuffer.wrap(first)).plan(), new WriteOptions("Test"));

        assertThat(stitchesOf(second)).isEqualTo(stitchesOf(first));
    }

    private static byte[] stitchesOf(byte[] file) {
        int start = 22 + 512;
        int length = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).getInt(start + 2) & 0xFFFFFF;
        return Arrays.copyOfRange(file, start, start + length);
    }

    private static void assertSame(StitchBlock actual, StitchBlock expected) {
        assertThat(actual.thread()).isEqualTo(expected.thread());
        assertThat(actual.commands()).hasSameSizeAs(expected.commands());
        for (int i = 0; i < expected.commands().size(); i++) {
            Command from = expected.commands().get(i);
            Command to = actual.commands().get(i);
            assertThat(to).hasSameClassAs(from);
            assertClose(position(to), position(from));
        }
    }

    private static void assertClose(Point actual, Point expected) {
        assertThat(Math.abs(actual.x() - expected.x())).isLessThanOrEqualTo(TOLERANCE);
        assertThat(Math.abs(actual.y() - expected.y())).isLessThanOrEqualTo(TOLERANCE);
    }

    private static Point position(Command command) {
        return switch (command) {
            case Command.Stitch(Point to) -> to;
            case Command.Jump(Point to) -> to;
            case Command.Trim _ -> Point.ORIGIN;
        };
    }

    @Provide
    Arbitrary<StitchPlan> plans() {
        return blocks().list().ofMinSize(1).ofMaxSize(12).map(StitchPlan::new)
                .filter(plan -> plan.stitchCount() > 0);
    }

    private static Arbitrary<StitchBlock> blocks() {
        Arbitrary<ThreadColor> threads = Arbitraries.of(PecPalette.threads());
        Arbitrary<List<Command>> commands = commands().list().ofMaxSize(60);
        return Combinators.combine(threads, commands).as(StitchBlock::new);
    }

    private static Arbitrary<Command> commands() {
        // Mostly short moves around one place, and some across the whole range that fits in one entry.
        Arbitrary<Double> near = Arbitraries.doubles().between(-4, 4).ofScale(4);
        Arbitrary<Double> far = Arbitraries.doubles().between(-102, 102).ofScale(4);
        Arbitrary<Double> coordinate = Arbitraries.frequencyOf(
                Tuple.of(3, near), Tuple.of(1, far));
        Arbitrary<Point> points = Combinators.combine(coordinate, coordinate).as(Point::new);
        return Arbitraries.frequencyOf(
                Tuple.of(8, points.map(Command.Stitch::new)),
                Tuple.of(2, points.map(Command.Jump::new)),
                Tuple.of(1, Arbitraries.create(Command.Trim::new)));
    }
}
