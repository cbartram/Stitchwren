// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

class OptimizeProperties {
    @Property(tries = 3000)
    void keepsEveryStitchWithItsThreadAndNeverAddsAThreadChange(@ForAll long seed,
            @ForAll @IntRange(min = 1, max = 30) int parts, @ForAll @IntRange(min = 20, max = 600) int side) {
        StitchPlan first = RandomParts.plan(seed, parts, side);
        Stitched result = sorted(first);

        assertThat(result.plan().threadChanges()).isLessThanOrEqualTo(first.threadChanges());
        List<BlockRef> refs = result.origins().stream().flatMap(List::stream).toList();
        assertThat(refs).doesNotHaveDuplicates().hasSize(parts);
        for (int i = 0; i < result.plan().blocks().size(); i++) {
            StitchBlock block = result.plan().blocks().get(i);
            List<Point> expected = new ArrayList<>();
            for (BlockRef ref : result.origins().get(i)) {
                StitchBlock source = first.blocks().get(ref.block());
                assertThat(block.thread()).isEqualTo(source.thread());
                expected.addAll(stitches(source));
            }
            assertThat(stitches(block)).isEqualTo(expected);
        }
        assertThat(sorted(first)).isEqualTo(result);
    }

    @Property(tries = 3000)
    void sewsNoLineThatNoPartHasAndCutsTheThreadBetweenParts(@ForAll long seed,
            @ForAll @IntRange(min = 2, max = 30) int parts, @ForAll @IntRange(min = 20, max = 600) int side) {
        StitchPlan first = RandomParts.plan(seed, parts, side);
        Stitched result = sorted(first);
        if (result.plan().equals(first)) {
            return;
        }

        Map<List<Point>, Integer> own = new HashMap<>();
        first.blocks().forEach(block -> lines(new StitchPlan(List.of(block)), false)
                .forEach(line -> own.merge(line, 1, Integer::sum)));
        Map<List<Point>, Integer> inFile = new HashMap<>();
        lines(first, true).forEach(line -> inFile.merge(line, 1, Integer::sum));
        Map<List<Point>, Integer> sewn = new HashMap<>();
        lines(result.plan(), true).forEach(line -> sewn.merge(line, 1, Integer::sum));
        // Every line of a part is sewn, and what is sewn on top of those is a line that the file has too.
        own.forEach((line, times) -> assertThat(sewn.getOrDefault(line, 0)).isGreaterThanOrEqualTo(times));
        sewn.forEach((line, times) -> assertThat(times).isLessThanOrEqualTo(
                Math.max(own.getOrDefault(line, 0), inFile.getOrDefault(line, 0))));

        List<Integer> order = result.origins().stream().flatMap(List::stream).map(BlockRef::block).toList();
        boolean uncut = false;
        int previous = -1;
        for (int at : order) {
            List<Command> commands = first.blocks().get(at).commands();
            if (commands.stream().noneMatch(Command.Stitch.class::isInstance)) {
                continue;
            }
            // Behind a new neighbor, the thread is cut, unless the part begins where the one before ends.
            if (previous >= 0 && previous != sewnBefore(first, at)
                    && stitches(first.blocks().get(previous)).getLast()
                            .distanceTo(stitches(first.blocks().get(at)).getFirst()) > StartingValues.LOCK_JUMP_MM) {
                assertThat(sewnCut(result, first, at)).as("cut before part %d", at).isTrue();
            }
            previous = at;
        }
    }

    /** The part with stitches before this one in the file, or -1. */
    private static int sewnBefore(StitchPlan plan, int part) {
        int before = part - 1;
        while (before >= 0 && plan.blocks().get(before).stitchCount() == 0) {
            before--;
        }
        return before;
    }

    /** Whether the new plan cuts the thread, or changes it, between the stitch before this part and its first. */
    private static boolean sewnCut(Stitched result, StitchPlan first, int part) {
        Point start = stitches(first.blocks().get(part)).getFirst();
        for (int i = 0; i < result.plan().blocks().size(); i++) {
            if (result.origins().get(i).stream().noneMatch(ref -> ref.block() == part)) {
                continue;
            }
            int before = 0;
            for (BlockRef ref : result.origins().get(i)) {
                if (ref.block() == part) {
                    break;
                }
                before += stitches(first.blocks().get(ref.block())).size();
            }
            if (before == 0) {
                return true;
            }
            int seen = 0;
            boolean cut = false;
            for (Command command : result.plan().blocks().get(i).commands()) {
                if (command instanceof Command.Trim) {
                    cut = true;
                } else if (command instanceof Command.Stitch(Point to)) {
                    if (seen == before) {
                        assertThat(to).isEqualTo(start);
                        return cut;
                    }
                    seen++;
                    cut = false;
                }
            }
        }
        return false;
    }

    /**
     * Where the order of two parts changed, their groups don't touch. The groups are found once more here, the slow
     * way: two sets of points are as far apart as the widest gap that a look from any direction shows.
     */
    @Property(tries = 600)
    void onlyPartsOfGroupsThatLieApartChangePlaces(@ForAll long seed, @ForAll @IntRange(min = 2, max = 12) int parts,
            @ForAll @IntRange(min = 20, max = 1000) int side) {
        StitchPlan first = RandomParts.plan(seed, parts, side);
        Stitched result = sorted(first);
        Map<Integer, Integer> place = new HashMap<>();
        result.origins().stream().flatMap(List::stream).forEach(ref -> place.put(ref.block(), place.size()));
        int[] group = Groups.of(first.blocks());
        double reach = 2 * StartingValues.GROUP_MARGIN_MM;
        // A little less than the reach, so that the slow way never joins more than the quick one, and a little more.
        int[] tight = slowGroups(first, reach - 0.2);
        int[] loose = slowGroups(first, reach + 1e-6);

        for (int i = 0; i < parts; i++) {
            for (int j = i + 1; j < parts; j++) {
                if (tight[i] == tight[j]) {
                    assertThat(group[i]).as("parts %d and %d are one group", i, j).isEqualTo(group[j]);
                }
                if (group[i] == group[j]) {
                    assertThat(loose[i]).as("parts %d and %d lie apart", i, j).isEqualTo(loose[j]);
                    assertThat(place.get(i)).as("parts %d and %d of one group", i, j).isLessThan(place.get(j));
                }
            }
        }
    }

    /** For each part, the number of its group, when groups up to this far apart count as touching. */
    private static int[] slowGroups(StitchPlan plan, double reach) {
        List<List<Point>> points = new ArrayList<>();
        Point needle = null;
        for (StitchBlock block : plan.blocks()) {
            List<Point> own = new ArrayList<>();
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    if (needle != null) {
                        own.add(needle);
                    }
                    own.add(to);
                    needle = to;
                } else if (command instanceof Command.Jump(Point to)) {
                    needle = to;
                }
            }
            points.add(own);
        }
        int[] group = IntStream.range(0, points.size()).toArray();
        boolean joined = true;
        while (joined) {
            joined = false;
            for (int i = 0; i < group.length; i++) {
                for (int j = i + 1; j < group.length; j++) {
                    if (group[i] != group[j] && !points.get(i).isEmpty() && !points.get(j).isEmpty()
                            && gap(of(points, group, group[i]), of(points, group, group[j])) <= reach) {
                        int gone = group[j];
                        int kept = group[i];
                        group = Arrays.stream(group).map(g -> g == gone ? kept : g).toArray();
                        joined = true;
                    }
                }
            }
        }
        return group;
    }

    private static List<Point> of(List<List<Point>> points, int[] group, int number) {
        return IntStream.range(0, group.length)
                .filter(i -> group[i] == number)
                .boxed()
                .flatMap(i -> points.get(i).stream())
                .toList();
    }

    /** How far apart the hulls of two sets of points are, or up to a tenth of a millimeter less. */
    private static double gap(List<Point> one, List<Point> other) {
        double widest = 0;
        for (int step = 0; step < 3600; step++) {
            double x = Math.cos(2 * Math.PI * step / 3600);
            double y = Math.sin(2 * Math.PI * step / 3600);
            double end = one.stream().mapToDouble(p -> p.x() * x + p.y() * y).max().orElseThrow();
            double start = other.stream().mapToDouble(p -> p.x() * x + p.y() * y).min().orElseThrow();
            widest = Math.max(widest, start - end);
        }
        return widest;
    }

    /**
     * Wherever two parts of the file follow each other with one thread, the new plan still has a block boundary, with
     * the same parts before it as in the file. So the stops stay, and no part crosses one.
     */
    @Property(tries = 3000)
    void keepsEveryStopAndTheSidesOfIt(@ForAll long seed, @ForAll @IntRange(min = 2, max = 30) int parts,
            @ForAll @IntRange(min = 20, max = 600) int side) {
        StitchPlan first = RandomParts.plan(seed, parts, side);
        Stitched result = sorted(first);

        int previous = -1;
        for (int i = 0; i < parts; i++) {
            StitchBlock block = first.blocks().get(i);
            if (block.stitchCount() == 0) {
                continue;
            }
            if (previous >= 0 && first.blocks().get(previous).thread().equals(block.thread())) {
                for (int last = previous; last < i; last++) {
                    assertStop(result, last);
                }
            }
            previous = i;
        }
    }

    /** A block ends where all source blocks up to this one, and no other, are sewn. */
    private static void assertStop(Stitched result, int last) {
        int sewn = 0;
        int highest = -1;
        for (List<BlockRef> refs : result.origins()) {
            sewn += refs.size();
            highest = Math.max(highest, refs.stream().mapToInt(BlockRef::block).max().orElseThrow());
            if (sewn == last + 1) {
                break;
            }
        }
        assertThat(sewn).as("blocks before the stop after part %d", last).isEqualTo(last + 1);
        assertThat(highest).as("parts before the stop after part %d", last).isEqualTo(last);
    }

    /**
     * Parts that lie apart can't hide each other, and parts that overlap keep their order, so not one pixel differs.
     */
    @Property(tries = 1000)
    void looksTheSame(@ForAll long seed, @ForAll @IntRange(min = 2, max = 40) int parts,
            @ForAll @IntRange(min = 50, max = 500) int side) {
        StitchPlan first = RandomParts.plan(seed, parts, side);
        if (first.bounds().isEmpty()) {
            return;
        }
        PixelArea area = PixelArea.covering(first.bounds().get(), 12);

        assertThat(pixels(sorted(first).plan(), area)).isEqualTo(pixels(first, area));
    }

    static Stitched sorted(StitchPlan plan) {
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), plan).withFewerThreadChanges(true);
        return unfinished(document);
    }

    /** The chain without its last step, so without the locks and the trims of the finishing. */
    static Stitched unfinished(Document document) {
        Stitched result = Stitched.EMPTY;
        for (PlanStep step : PlanChain.STEPS.subList(0, PlanChain.STEPS.size() - 1)) {
            result = step.apply(result, document);
        }
        return result;
    }

    static int[] pixels(StitchPlan plan, PixelArea area) {
        BufferedImage image = PlanRenderer.render(PreparedPlan.of(plan), area,
                new RenderOptions(0xFFFFFF, Optional.empty(), false));
        return image.getRGB(0, 0, area.width(), area.height(), null, 0, area.width());
    }

    private static List<Point> stitches(StitchBlock block) {
        return block.commands().stream()
                .flatMap(command -> command instanceof Command.Stitch(Point to)
                        ? java.util.stream.Stream.of(to) : java.util.stream.Stream.empty())
                .toList();
    }

    /**
     * Every stitch that moves the needle, as where it comes from and where it goes. A part that is looked at alone
     * starts where its first jump or stitch is.
     *
     * @param across whether the needle stays where it is between blocks
     */
    private static List<List<Point>> lines(StitchPlan plan, boolean across) {
        List<List<Point>> lines = new ArrayList<>();
        Point needle = null;
        for (StitchBlock block : plan.blocks()) {
            needle = across ? needle : null;
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    if (needle != null && !needle.equals(to)) {
                        lines.add(List.of(needle, to));
                    }
                    needle = to;
                } else if (command instanceof Command.Jump(Point to)) {
                    needle = to;
                }
            }
        }
        return lines;
    }
}
