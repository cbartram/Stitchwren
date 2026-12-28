// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Turning by right angles, mirroring and moving keep the shape of the stitches exactly, in the bytes of the file. It is
 * compared in whole steps of 0.1 mm between each stitch and the next, after writing and reading back.
 */
class ShapeBytesProperties {
    private static final SourceFile SOURCE =
            new SourceFile("a.pes", "pes", FileBytes.of(new byte[] {1}), List.of());

    /** A change of the transform, and what it does to the way from one stitch to the next. */
    private record Change(int quarters, boolean leftToRight, boolean topToBottom, int moveX, int moveY) {
        Transform apply(Transform transform) {
            Transform next = leftToRight ? transform.mirroredLeftToRight() : transform;
            next = topToBottom ? next.mirroredTopToBottom() : next;
            next = next.turnedBy(90 * quarters);
            // In hundredths of a millimeter, so that many moves end between two steps of the file.
            return next.movedBy(moveX / 100.0, moveY / 100.0);
        }

        long[] apply(long[] step) {
            long x = leftToRight ? -step[0] : step[0];
            long y = topToBottom ? -step[1] : step[1];
            for (int i = 0; i < quarters; i++) {
                long turned = -y;
                y = x;
                x = turned;
            }
            return new long[] {x, y};
        }
    }

    @Property(tries = 2000)
    void theShapeSurvivesRightAnglesMirroringAndMoves(@ForAll("plans") StitchPlan plan,
            @ForAll("changes") Change change) throws Exception {
        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            StitchPlan file = readBack(codec, plan);
            Document document = Document.EMPTY.add(SOURCE, file);
            ImportedDesign design = (ImportedDesign) document.objects().getFirst();
            Document changed = document.with(design.withTransform(change.apply(design.transform())));

            List<long[]> before = steps(readBack(codec, PlanChain.run(document).plan()));
            List<long[]> after = steps(readBack(codec, PlanChain.run(changed).plan()));

            assertThat(after).containsExactlyElementsOf(before.stream().map(change::apply).toList());
        }
    }

    @Example
    void aMovedDesignThatStartsWithAStitchSewsNothingOnTheWayThere() throws Exception {
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "", "", ""),
                List.of(new Command.Stitch(new Point(0, 0)), new Command.Stitch(new Point(2, 0))))));
        Document document = Document.EMPTY.add(SOURCE, plan);
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();

        StitchPlan moved = PlanChain.run(document.with(design.withTransform(design.transform().movedTo(40, 0))))
                .plan();

        assertThat(readBack(new DstCodec(), moved).stitchCount()).isEqualTo(2);
    }

    private static StitchPlan readBack(DesignCodec codec, StitchPlan plan) throws Exception {
        return codec.read(ByteBuffer.wrap(codec.write(plan, new WriteOptions("Test")))).plan();
    }

    private static List<long[]> steps(StitchPlan plan) {
        List<long[]> steps = new ArrayList<>();
        Point last = null;
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    if (last != null) {
                        steps.add(new long[] {Math.round(to.x() * 10) - Math.round(last.x() * 10),
                                Math.round(to.y() * 10) - Math.round(last.y() * 10)});
                    }
                    last = to;
                }
            }
        }
        return steps;
    }

    @Provide
    Arbitrary<Change> changes() {
        Arbitrary<Integer> move = Arbitraries.oneOf(Arbitraries.of(0, 5, -5, 15, 25),
                Arbitraries.integers().between(-2000, 2000));
        return Combinators.combine(Arbitraries.integers().between(0, 3), Arbitraries.of(true, false),
                Arbitraries.of(true, false), move, move).as(Change::new);
    }

    /** Stitches on whole steps of the file, so that the area they sew is as often odd in width as even. */
    @Provide
    Arbitrary<StitchPlan> plans() {
        Arbitrary<Integer> at = Arbitraries.integers().between(-50, 51);
        Arbitrary<Command> stitch = Combinators.combine(at, at)
                .as((x, y) -> new Command.Stitch(new Point(x / 10.0, y / 10.0)));
        return stitch.list().ofMinSize(2).ofMaxSize(40).map(commands -> new StitchPlan(
                List.of(new StitchBlock(new ThreadColor(0, "", "", ""), commands))));
    }
}
