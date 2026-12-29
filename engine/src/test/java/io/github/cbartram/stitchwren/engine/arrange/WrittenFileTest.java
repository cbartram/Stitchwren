// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the outline of a design says, compared with the bytes of the files, for every size up to beyond the field. */
class WrittenFileTest {
    private static final List<DesignCodec> CODECS = List.of(new PesCodec(), new DstCodec());
    private static final double[] SCALES = {0.2, 0.5, 1.5, 2.5, 5};
    private static final int[] ANGLES = {0, 90_000, 180_000, 270_000, 30_000};
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);
    private static final Field FIELD = Field.of(MACHINE);

    @Test
    void everySizeAtTheEdgesOfTheFieldIsInsideExactlyWhenItIsWrittenInside() throws Exception {
        for (double scale : SCALES) {
            for (int angle : ANGLES) {
                for (boolean mirrored : new boolean[] {false, true}) {
                    Transform transform = new Transform(0, 0, angle, mirrored, scale);
                    for (int size = 1; size <= 220; size++) {
                        checkAtEdges(corners(size, size / 2 + 1), transform, size);
                    }
                }
            }
        }
    }

    private static void checkAtEdges(StitchPlan source, Transform transform, int size) throws Exception {
        Outline outline = Outline.of(source).orElseThrow();
        Bounds still = outline.bounds(transform);
        // An edge of the design from two steps inside of an edge of the field to two steps outside.
        int beside = size % 5 - 2;
        boolean low = size % 2 == 0;
        double x = (low ? -50 - still.minX() : 50 - still.maxX()) + beside / 10.0;
        double y = (low ? 50 - still.maxY() : -50 - still.minY()) - beside / 10.0;
        for (Transform moved : List.of(transform.movedTo(x, 0), transform.movedTo(0, y))) {
            StitchPlan made = made(source, moved);
            Bounds bounds = outline.bounds(moved);
            assertThat(bounds).isEqualTo(area(made));
            assertThat(outline.inside(moved, FIELD)).isEqualTo(HoopFit.inside(made, MACHINE));
            for (DesignCodec codec : CODECS) {
                StitchPlan read = readBack(codec, made);
                assertThat(area(read)).isEqualTo(bounds);
                assertThat(outline.inside(moved, FIELD)).isEqualTo(HoopFit.inside(read, MACHINE));
            }
        }
    }

    @Test
    void aMoveByWholeStepsNeverChangesTheShapeInTheFile() throws Exception {
        List<Command> commands = new ArrayList<>();
        for (int d = -600; d <= 600; d++) {
            commands.add(new Command.Stitch(new Point(d / 10.0, Math.floorMod(d, 7) / 10.0)));
        }
        StitchPlan source = plan(commands);
        for (double scale : SCALES) {
            for (int angle : ANGLES) {
                for (boolean mirrored : new boolean[] {false, true}) {
                    Transform transform = new Transform(0, 0, angle, mirrored, scale);
                    for (DesignCodec codec : CODECS) {
                        List<long[]> still = stitches(readBack(codec, made(source, transform)));
                        for (int move : new int[] {1, -13, 500}) {
                            Transform moved = transform.movedTo(move / 10.0, -move / 10.0);
                            List<long[]> there = stitches(readBack(codec, made(source, moved)));
                            assertThat(there).containsExactlyElementsOf(
                                    still.stream().map(at -> new long[] {at[0] + move, at[1] - move}).toList());
                        }
                    }
                }
            }
        }
    }

    @Test
    void aDesignThatWasNotTransformedIsWrittenAsItIs() throws Exception {
        for (int size = 1; size <= 220; size++) {
            StitchPlan source = corners(size, size / 2 + 1);
            for (DesignCodec codec : CODECS) {
                assertThat(codec.write(made(source, Transform.IDENTITY), new WriteOptions("Test")))
                        .isEqualTo(codec.write(source, new WriteOptions("Test")));
            }
        }
    }

    /** The corners of a rectangle, in steps of 0.1 mm, a little beside the middle of the hoop. */
    private static StitchPlan corners(int width, int height) {
        List<Command> commands = new ArrayList<>();
        for (int[] at : new int[][] {{0, 0}, {width, 0}, {width, height}, {0, height}}) {
            commands.add(new Command.Stitch(new Point((at[0] - 13) / 10.0, (at[1] + 7) / 10.0)));
        }
        return plan(commands);
    }

    private static StitchPlan plan(List<Command> commands) {
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "", "", ""), commands)));
    }

    private static StitchPlan made(StitchPlan source, Transform transform) {
        Document document = Document.EMPTY.add(
                new SourceFile("a.pes", "pes", FileBytes.of(new byte[0]), List.of()), source);
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();
        return PlanChain.run(document.with(design.withTransform(transform))).plan();
    }

    private static StitchPlan readBack(DesignCodec codec, StitchPlan plan) throws Exception {
        return codec.read(ByteBuffer.wrap(codec.write(plan, new WriteOptions("Test")))).plan();
    }

    private static Bounds area(StitchPlan plan) {
        HoopFit.Area sewn = HoopFit.sewn(plan).orElseThrow();
        return new Bounds(sewn.minX() / 10.0, sewn.minY() / 10.0, sewn.maxX() / 10.0, sewn.maxY() / 10.0);
    }

    private static List<long[]> stitches(StitchPlan plan) {
        return plan.blocks().stream().flatMap(block -> block.commands().stream())
                .filter(command -> command instanceof Command.Stitch)
                .map(command -> ((Command.Stitch) command).to())
                .map(to -> new long[] {Math.round(to.x() * 10), Math.round(to.y() * 10)})
                .toList();
    }
}
