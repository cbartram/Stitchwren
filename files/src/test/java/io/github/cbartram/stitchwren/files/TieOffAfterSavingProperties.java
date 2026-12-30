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
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.rules.ShortStitches;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Layouts that were saved for the machine and opened again as one design, which has no marks on its added locks. */
class TieOffAfterSavingProperties {
    private static final List<ThreadColor> THREADS =
            List.of(PecPalette.threads().get(4), PecPalette.threads().get(1));

    /** Two copies of a run that ends in three stitches of 0.2 mm, 20 mm apart. */
    @ParameterizedTest
    @ValueSource(strings = {"0 25 50 75 100 102 100 102", "0 25 50 75 100 102 104 106",
        "2 0 2 0 25 50 75 100"})
    void theExampleSaysTheSameAfterSaving(String places) throws Exception {
        List<Command> commands = new ArrayList<>();
        for (String place : places.split(" ")) {
            commands.add(stitch(Integer.parseInt(place), 0));
        }
        StitchPlan run = new StitchPlan(List.of(new StitchBlock(THREADS.getFirst(), commands)));
        Document document = add(add(Document.EMPTY, run, new Transform(0, 0, 0, false, 1)), run,
                new Transform(0, 20, 0, false, 1));
        StitchPlan layout = PlanChain.run(document).plan();

        assertThat(layout.stitchCount()).isGreaterThan(2 * run.stitchCount());
        assertThat(ShortStitches.count(layout)).isZero();
        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            StitchPlan opened = opened(layout, codec);
            assertThat(ShortStitches.count(opened)).isZero();
            assertThat(ShortStitches.merge(opened)).isEqualTo(opened);
        }
    }

    /** Stitches as an added lock has them, then a lump in one hole or in two that are 0.1 mm or 0.2 mm apart. */
    @ParameterizedTest
    @CsvSource({"100,0", "30,1", "15,1", "4,2", "3,1", "3,0"})
    void aLumpBehindALockIsReportedInAFile(int stitches, int way) throws Exception {
        List<Command> commands = new ArrayList<>();
        for (int x : new int[] {0, 6, 0, 6, 0}) {
            commands.add(stitch(x, 0));
        }
        for (int i = 1; i <= stitches; i++) {
            commands.add(stitch(i % 2 * way, 0));
        }
        for (int i = 1; i <= 4; i++) {
            commands.add(stitch(25 * i, 0));
        }
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(THREADS.getFirst(), commands)));

        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            assertThat(ShortStitches.count(opened(plan, codec))).isEqualTo(stitches);
        }
    }

    /**
     * Designs that begin and end with up to three stitches of 0.2 mm, moved, mirrored and turned by quarters, so that
     * their stitches stay as long as they are.
     */
    @Property(tries = 3000)
    void aLayoutOfTiedOffDesignsSaysNothingAfterSaving(@ForAll long seed) throws Exception {
        Random random = new Random(seed);
        Document document = Document.EMPTY;
        int designs = 2 + random.nextInt(3);
        for (int i = 0; i < designs; i++) {
            document = add(document, tied(random), new Transform(0, 25 * i - 40, 90 * random.nextInt(4),
                    random.nextBoolean(), 1));
        }
        StitchPlan layout = PlanChain.run(document).plan();

        assertThat(ShortStitches.count(layout)).isZero();
        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            assertThat(ShortStitches.count(opened(layout, codec))).isZero();
        }
    }

    /** At any angle and size the file may get a warning, but never says less than the layout. */
    @Property(tries = 3000)
    void aFileSaysNoLessThanItsLayout(@ForAll long seed) throws Exception {
        Random random = new Random(seed);
        Document document = Document.EMPTY;
        int designs = 2 + random.nextInt(2);
        for (int i = 0; i < designs; i++) {
            StitchPlan design = tied(random);
            if (random.nextBoolean()) {
                List<Command> commands = new ArrayList<>(design.blocks().getFirst().commands());
                Command.Stitch last = (Command.Stitch) commands.getLast();
                for (int lump = 4 + random.nextInt(30); lump > 0; lump--) {
                    commands.add(last);
                }
                design = new StitchPlan(List.of(design.blocks().getFirst().withCommands(commands)));
            }
            document = add(document, design, new Transform(0, 25 * i - 25, random.nextInt(360),
                    random.nextBoolean(), 0.8 + random.nextInt(9) / 20.0));
        }
        StitchPlan layout = PlanChain.run(document).plan();

        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            assertThat(ShortStitches.count(opened(layout, codec)))
                    .isGreaterThanOrEqualTo(ShortStitches.count(layout));
        }
    }

    /** A run of 2.5 mm stitches with a tie off of 0.2 mm at each end, or none, back and forth or forward. */
    private static StitchPlan tied(Random random) {
        List<Command> commands = new ArrayList<>();
        int start = random.nextInt(4);
        boolean forward = random.nextBoolean();
        for (int i = start; i > 0; i--) {
            commands.add(stitch(forward ? -2 * i : i % 2 * 2, 0));
        }
        int x = 0;
        commands.add(stitch(x, 0));
        for (int i = 2 + random.nextInt(5); i > 0; i--) {
            x += 25;
            commands.add(stitch(x, 0));
        }
        int end = random.nextInt(4);
        boolean on = random.nextBoolean();
        for (int i = 1; i <= end; i++) {
            commands.add(stitch(x + (on ? 2 * i : -(i % 2) * 2), 0));
        }
        return new StitchPlan(List.of(new StitchBlock(THREADS.get(random.nextInt(2)), commands)));
    }

    private static Document add(Document document, StitchPlan design, Transform transform) {
        SourceFile file = new SourceFile("a.pes", "pes", FileBytes.of(new byte[] {1}), List.of());
        Document added = document.add(file, design);
        ImportedDesign last = (ImportedDesign) added.objects().getLast();
        return added.with(last.withTransform(transform));
    }

    private static StitchPlan opened(StitchPlan plan, DesignCodec codec) throws Exception {
        return codec.read(ByteBuffer.wrap(codec.write(plan, new WriteOptions("Test")))).plan();
    }

    private static Command stitch(int x, int y) {
        return new Command.Stitch(new Point(x / 10.0, y / 10.0));
    }
}
