// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.ids;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The size that is shown is the size that the file holds, and nothing is written outside of the sewing field. */
class ShownSizeTest {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

    private DesignViewModel designs;
    private ArrangeViewModel arrange;
    private DesignFactsViewModel facts;

    /** A design with an odd or even number of steps, with trims, also at its edges. */
    private static StitchPlan random(Random random) {
        int width = 100 + random.nextInt(1400);
        int height = 100 + random.nextInt(1400);
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            Point to = new Point((random.nextInt(width + 1) - width / 2) / 10.0,
                    (random.nextInt(height + 1) - height / 2) / 10.0);
            commands.add(i % 9 == 0 ? new Command.Jump(to) : new Command.Stitch(to));
        }
        for (Point corner : List.of(new Point(-(width / 2) / 10.0, -(height / 2) / 10.0),
                new Point((width - width / 2) / 10.0, (height - height / 2) / 10.0))) {
            commands.add(new Command.Jump(corner));
            commands.add(new Command.Stitch(corner));
            commands.add(new Command.Trim());
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x204060, "Blue", "", ""), commands)));
    }

    private String fact() {
        return facts.factsProperty().get().stream().filter(fact -> fact.name().equals("Size")).findFirst()
                .orElseThrow().value();
    }

    private static StitchPlan written(StitchPlan plan, DesignCodec codec, String name) throws Exception {
        Prepared prepared = DesignFiles.prepare(plan, codec, name, MACHINE,
                LengthUnit.MILLIMETERS);
        assertThat(prepared.findings()).noneMatch(finding -> finding.severity() == Severity.ERROR);
        return codec.read(ByteBuffer.wrap(prepared.checkedBytes())).plan();
    }

    /** The farthest that any stitch or jump goes from the middle, in steps of 0.1 mm. */
    private static long[] farthest(StitchPlan plan) {
        long[] far = new long[2];
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                Point to = switch (command) {
                    case Command.Stitch(Point at) -> at;
                    case Command.Jump(Point at) -> at;
                    case Command.Trim _ -> null;
                };
                if (to != null) {
                    far[0] = Math.max(far[0], Math.abs(Math.round(to.x() * 10)));
                    far[1] = Math.max(far[1], Math.abs(Math.round(to.y() * 10)));
                }
            }
        }
        return far;
    }

    /** The extents in the header of a DST file, which count from the middle. */
    private static void assertHeaderInside(byte[] dst) {
        Matcher extents = Pattern.compile("([+-])([XY]):\\s*(\\d+)")
                .matcher(new String(dst, 0, 512, StandardCharsets.ISO_8859_1));
        while (extents.find()) {
            assertThat(Integer.parseInt(extents.group(3))).isLessThanOrEqualTo(500);
        }
    }

    @Test
    void theFactsTheDesignsTabAndTheFileSayTheSame() throws Exception {
        Random random = new Random(19);
        for (int i = 0; i < 300; i++) {
            open(random(random));
            if (i % 3 != 0) {
                arrange.type(ArrangeViewModel.Measure.ANGLE, Integer.toString(random.nextInt(360)),
                        designs.pickedDesignsProperty().get());
            }
            arrange.run(ArrangeViewModel.Action.FIT);
            StitchPlan plan = designs.planProperty().get();

            StitchPlan pes = written(plan, new PesCodec(), "a");
            var size = pes.bounds().orElseThrow();
            String expected = LengthUnit.MILLIMETERS.format(size.width(), size.height());
            assertThat(fact()).isEqualTo(expected);
            assertThat(arrange.panel().rows().getFirst().size()).isEqualTo(expected);
            assertThat(arrange.panel().values().get(ArrangeViewModel.Measure.WIDTH))
                    .isEqualTo(TypedText.length(size.width(), LengthUnit.MILLIMETERS));
            assertThat(farthest(pes)[0]).isLessThanOrEqualTo(500);
            assertThat(farthest(pes)[1]).isLessThanOrEqualTo(500);

            StitchPlan dst = written(plan, new DstCodec(), "a");
            assertThat(farthest(dst)[0]).isLessThanOrEqualTo(500);
            assertThat(farthest(dst)[1]).isLessThanOrEqualTo(500);
            assertHeaderInside(DesignFiles.prepare(plan, new DstCodec(), "a", MACHINE, LengthUnit.MILLIMETERS)
                    .checkedBytes());
        }
    }

    /** The sizes that the list shows, and the one that is read out, against the bytes of the file. */
    private void assertTabShowsTheBytes(Outlines outlines) throws Exception {
        StitchPlan plan = designs.planProperty().get();
        StitchPlan file = written(plan, new PesCodec(), "a");
        assertThat(file.blocks()).hasSameSizeAs(plan.blocks());
        for (ArrangeViewModel.Row row : arrange.panel().rows()) {
            List<StitchBlock> own = new ArrayList<>();
            for (int i = 0; i < plan.blocks().size(); i++) {
                if (plan.blocks().get(i).objectId().equals(row.id())) {
                    own.add(file.blocks().get(i));
                }
            }
            var size = new StitchPlan(own).bounds().orElseThrow();
            assertThat(row.size()).isEqualTo(LengthUnit.MILLIMETERS.format(size.width(), size.height()));
        }
        var all = file.bounds().orElseThrow();
        String whole = LengthUnit.MILLIMETERS.format(all.width(), all.height());
        assertThat(fact()).isEqualTo(whole);
        var picked = outlines.arrangement().items();
        assertThat(Announcement.of(picked.stream().map(item -> "a").toList(),
                picked.stream().map(Outlines.Item::placed).toList(), outlines.arrangement().written(picked),
                Field.of(MACHINE), LengthUnit.MILLIMETERS)).contains("size " + whole);
        if (picked.size() == 1) {
            assertThat(arrange.panel().values().get(ArrangeViewModel.Measure.HEIGHT))
                    .isEqualTo(TypedText.length(all.height(), LengthUnit.MILLIMETERS));
            assertThat(arrange.panel().values().get(ArrangeViewModel.Measure.WIDTH))
                    .isEqualTo(TypedText.length(all.width(), LengthUnit.MILLIMETERS));
        }
    }

    /** Applies the fix of the check, which moves the whole plan and may shrink it. */
    private boolean applyFieldFix() {
        var fix = facts.findingsProperty().get().stream().filter(finding -> finding.code().equals("OUTSIDE_FIELD"))
                .findFirst();
        return fix.isPresent() && designs.applyFix(fix.get(), designs.planProperty().get());
    }

    private Outlines open(StitchPlan... plans) {
        designs = TestDesigns.open(plans);
        MachineViewModel machines = new MachineViewModel(MACHINE);
        Outlines outlines = new Outlines(designs, Runnable::run, Runnable::run);
        arrange = new ArrangeViewModel(designs, outlines, machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
        facts = new DesignFactsViewModel(designs, machines, Runnable::run, Runnable::run);
        designs.pickDesigns(ids(designs));
        return outlines;
    }

    @Test
    void aShrunkStripeIsAsHighInTheTabAsInTheFile() throws Exception {
        List<Command> rows = new ArrayList<>();
        for (int row = 0; row <= 33; row++) {
            double y = row - 16.6;
            rows.add(new Command.Stitch(new Point(row % 2 == 0 ? -50.5 : 50.5, y)));
            rows.add(new Command.Stitch(new Point(row % 2 == 0 ? 50.5 : -50.5, y)));
        }
        rows.add(new Command.Stitch(new Point(50.5, 16.7)));
        Outlines outlines = open(new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "", "", ""), rows))));

        assertThat(applyFieldFix()).isTrue();

        assertTabShowsTheBytes(outlines);
    }

    @Test
    void shrunkAndCenteredLayoutsAreAsLargeInTheTabAsInTheFile() throws Exception {
        Random random = new Random(3);
        int fixed = 0;
        for (int i = 0; i < 400; i++) {
            boolean two = i % 3 == 0;
            // Up to a tenth too large for the field, or small and put beside the middle.
            int width = i % 2 == 0 ? 1001 + random.nextInt(105) : 200 + random.nextInt(500);
            int height = 100 + random.nextInt(900);
            StitchPlan first = sized(random, width, height);
            Outlines outlines = two ? open(first, sized(random, 100 + random.nextInt(300), height)) : open(first);
            double across = i % 2 == 0 ? random.nextInt(40) / 10.0 : 40 + random.nextInt(300) / 10.0;
            var moved = designs.documentProperty().get().objects().getFirst();
            designs.transform("Move design", java.util.Map.of(moved.id(), moved.transform().movedTo(across, 0)));
            if (applyFieldFix()) {
                fixed++;
                assertTabShowsTheBytes(outlines);
            }
        }
        assertThat(fixed).isGreaterThan(200);
    }

    /** Rows of this many steps of 0.1 mm. */
    private static StitchPlan sized(Random random, int width, int height) {
        List<Command> commands = new ArrayList<>();
        for (int row = 0; row < 12; row++) {
            double y = (row * height / 11 - height / 2) / 10.0;
            commands.add(new Command.Stitch(new Point(-(width / 2) / 10.0, y)));
            commands.add(new Command.Stitch(new Point((random.nextInt(width) - width / 2) / 10.0, y)));
            commands.add(new Command.Stitch(new Point((width - width / 2) / 10.0, y)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(random.nextInt(0xFFFFFF), "", "", ""),
                commands)));
    }
}
