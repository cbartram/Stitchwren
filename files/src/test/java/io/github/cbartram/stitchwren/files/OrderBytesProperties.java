// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.document.BlockRef;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

/** A new order of sewing, as it is in the bytes of a file that was written and read back. */
class OrderBytesProperties {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);
    private static final List<ThreadColor> THREADS =
            List.of(PecPalette.threads().get(4), PecPalette.threads().get(1), PecPalette.threads().get(12));

    @Property(tries = 3000)
    void pesSewsNoLineThatNoPartHas(@ForAll long seed, @ForAll @IntRange(min = 2, max = 20) int parts)
            throws Exception {
        assertSameLines(seed, parts, new PesCodec());
    }

    @Property(tries = 3000)
    void dstSewsNoLineThatNoPartHas(@ForAll long seed, @ForAll @IntRange(min = 2, max = 20) int parts)
            throws Exception {
        assertSameLines(seed, parts, new DstCodec());
    }

    /** The check sees the new order, and a fix, which works before the order, still takes its finding away. */
    @Property(tries = 2000)
    void everyFixStillWorks(@ForAll long seed, @ForAll @IntRange(min = 1, max = 12) int parts) {
        Document document = document(plan(seed, parts));
        for (int round = 0; round < 10; round++) {
            List<Finding> fixable = PlanValidator.validate(PlanChain.run(document).plan(), MACHINE).stream()
                    .filter(finding -> finding.fix().isPresent())
                    .toList();
            if (fixable.isEmpty()) {
                return;
            }
            var fixes = new ArrayList<>(document.fixes());
            fixes.add(fixable.getFirst().fix().orElseThrow().change());
            document = document.withFixes(fixes);
        }
        assertThat(PlanValidator.validate(PlanChain.run(document).plan(), MACHINE))
                .noneMatch(finding -> finding.fix().isPresent());
    }

    /**
     * Each line that the file sews comes as often as the parts have it, and no other. The needle stays where it is from
     * one block to the next, as it does in the machine.
     */
    private static void assertSameLines(long seed, int parts, DesignCodec codec) throws Exception {
        StitchPlan first = plan(seed, parts);
        Stitched result = PlanChain.run(document(first));
        if (result.plan().equals(first) || first.stitchCount() == 0) {
            return;
        }
        assertThat(result.origins().stream().flatMap(List::stream).map(BlockRef::block)).hasSize(parts);
        assertThat(result.plan().threadChanges()).isLessThan(first.threadChanges());

        StitchPlan unfinished = PlanChain.runWithoutFinishing(document(first)).plan();
        // A part that comes to stand first or last gets a lock there too.
        boolean ends = !stitches(unfinished).getFirst().equals(stitches(first).getFirst())
                || !stitches(unfinished).getLast().equals(stitches(first).getLast());
        Finishes.assertOnlyLocksAndTrims(unfinished, result.plan(), ends);
        StitchPlan read = codec.read(ByteBuffer.wrap(codec.write(unfinished, new WriteOptions("Test")))).plan();
        StitchPlan finished = codec.read(ByteBuffer.wrap(codec.write(result.plan(), new WriteOptions("Test")))).plan();
        assertThat(finished.stitchCount()).isEqualTo(read.stitchCount() + 4 * result.finishing().locks());

        Map<String, Integer> own = new HashMap<>();
        first.blocks().forEach(block -> count(own, new StitchPlan(List.of(block))));
        // What the file of the design as it is holds, where DST splits a long stitch into several lines.
        Map<String, Integer> inFile = new HashMap<>();
        StitchPlan asItWas = codec.read(ByteBuffer.wrap(codec.write(first, new WriteOptions("Test")))).plan();
        count(inFile, asItWas);
        Map<String, Integer> sewn = new HashMap<>();
        count(sewn, read);
        // Every line of a part is in the file, and what is there on top of those is a line that the source has too.
        own.forEach((line, times) -> assertThat(sewn.getOrDefault(line, 0)).isGreaterThanOrEqualTo(times));
        Map<String, Integer> sewnOn = sewnOn(unfinished);
        sewn.forEach((line, times) -> assertThat(times).isLessThanOrEqualTo(
                Math.max(own.getOrDefault(line, 0), inFile.getOrDefault(line, 0)) + sewnOn.getOrDefault(line, 0)));
        assertThat(read.stitchCount()).isBetween(first.stitchCount(), asItWas.stitchCount());
        assertThat(read.blocks()).hasSameSizeAs(result.plan().blocks());
    }

    /** Counts the moves with the needle down that go somewhere, from where to where. A trim ends the thread. */
    private static void count(Map<String, Integer> lines, StitchPlan plan) {
        Point needle = null;
        boolean first = true;
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    // The machine starts in the middle, so the first stitch of a file may come from there.
                    Point from = needle == null ? to : needle;
                    if (!at(from).equals(at(to))) {
                        lines.merge(at(from) + " " + at(to), 1, Integer::sum);
                    }
                    needle = to;
                    first = false;
                } else if (command instanceof Command.Jump(Point to)) {
                    needle = to;
                }
            }
        }
        assertThat(first && plan.stitchCount() > 0).isFalse();
    }

    /** The short lines that the thread sews on from one part into the next, where they begin at another place. */
    private static Map<String, Integer> sewnOn(StitchPlan plan) {
        Map<String, Integer> lines = new HashMap<>();
        for (StitchBlock block : plan.blocks()) {
            for (int place : block.sewnOn()) {
                Point from = stitches(new StitchPlan(List.of(
                        new StitchBlock(block.thread(), block.commands().subList(0, place))))).getLast();
                Point to = stitches(new StitchPlan(List.of(new StitchBlock(block.thread(),
                        block.commands().subList(place, block.commands().size()))))).getFirst();
                lines.merge(at(from) + " " + at(to), 1, Integer::sum);
            }
        }
        return lines;
    }

    private static List<Point> stitches(StitchPlan plan) {
        return plan.blocks().stream()
                .flatMap(block -> block.commands().stream())
                .flatMap(command -> command instanceof Command.Stitch(Point to) ? Stream.of(to) : Stream.empty())
                .toList();
    }

    private static String at(Point point) {
        return Math.round(point.x() * 10) + "," + Math.round(point.y() * 10);
    }

    private static Document document(StitchPlan plan) {
        SourceFile file = new SourceFile("a.pes", "pes", FileBytes.of(new byte[] {1}), List.of());
        return Document.EMPTY.add(file, plan).withFewerThreadChanges(true);
    }

    /**
     * Small parts spread over the field, most of them with a jump to their start. Some have long stitches, very short
     * ones, jumps and trims inside, or no stitch at all.
     */
    private static StitchPlan plan(long seed, int parts) {
        Random random = new Random(seed);
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < parts; i++) {
            List<Command> commands = new ArrayList<>();
            int x = random.nextInt(801) - 400;
            int y = random.nextInt(801) - 400;
            if (random.nextInt(4) > 0) {
                commands.add(new Command.Jump(point(x, y)));
            }
            int length = random.nextInt(10) == 0 ? 0 : 1 + random.nextInt(10);
            int step = random.nextInt(5) == 0 ? 2 : random.nextInt(8) == 0 ? 90 : 30;
            for (int stitch = 0; stitch < length; stitch++) {
                commands.add(new Command.Stitch(point(x, y)));
                x += random.nextInt(2 * step + 1) - step;
                y += random.nextInt(2 * step + 1) - step;
                if (random.nextInt(8) == 0) {
                    commands.add(new Command.Trim());
                    x += random.nextInt(401) - 200;
                    commands.add(new Command.Jump(point(x, y)));
                }
            }
            if (random.nextInt(3) == 0) {
                commands.add(new Command.Trim());
            }
            blocks.add(new StitchBlock(THREADS.get(random.nextInt(THREADS.size())), commands));
        }
        return new StitchPlan(blocks);
    }

    private static Point point(int x, int y) {
        return new Point(x / 10.0, y / 10.0);
    }
}
