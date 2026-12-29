// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import static io.github.cbartram.stitchwren.engine.document.OptimizeProperties.sorted;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OptimizeTest {
    private static final ThreadColor RED = RandomParts.THREADS.get(0);
    private static final ThreadColor OTHER_RED = RandomParts.THREADS.get(1);
    private static final ThreadColor BLUE = RandomParts.THREADS.get(2);
    private static final ThreadColor GREEN = RandomParts.THREADS.get(3);
    private static final ThreadColor YELLOW = RandomParts.THREADS.get(4);

    @Test
    void sewsTwoPartsOfOneThreadTogetherWithATrimAndAJump() {
        StitchBlock left = line(RED, 0, 0, 5, 0);
        StitchBlock apart = line(BLUE, 0, 10, 5, 10);
        StitchBlock right = line(RED, 20, 0, 25, 0);

        Stitched result = sorted(plan(left, apart, right));

        assertThat(result.plan().blocks()).extracting(StitchBlock::thread).containsExactly(RED, BLUE);
        assertThat(result.plan().blocks().getFirst().commands()).containsExactly(jump(0, 0), stitch(0, 0),
                stitch(5, 0), new Command.Trim(), jump(20, 0), stitch(20, 0), stitch(25, 0), new Command.Trim());
        assertThat(result.origins().getFirst()).extracting(BlockRef::block).containsExactly(0, 2);
    }

    /** A part that starts with a stitch is sewn from where the needle is, which stays so behind the same part. */
    @Test
    void keepsAPartAsItWasBehindTheSamePartAsInTheFile() {
        StitchBlock under = line(RED, 0, 0, 5, 0);
        StitchBlock onTop = new StitchBlock(BLUE, List.of(stitch(5, 1), stitch(2, -2)));
        StitchBlock green = line(GREEN, 30, 0, 35, 0);
        StitchBlock yellow = line(YELLOW, 45, 0, 50, 0);
        StitchBlock greenAgain = line(GREEN, 60, 0, 65, 0);

        Stitched result = sorted(plan(under, onTop, green, yellow, greenAgain));

        assertThat(result.origins()).extracting(refs -> refs.getFirst().block()).containsExactly(2, 0, 1, 3);
        assertThat(result.plan().blocks().get(2).commands())
                .containsExactly(stitch(5, 1), stitch(2, -2), new Command.Trim());
    }

    @Test
    void leavesThePlanAsItIsWhenTheDocumentDoesNotAsk() {
        StitchPlan plan = plan(line(RED, 0, 0, 5, 0), line(BLUE, 0, 10, 5, 10), line(RED, 20, 0, 25, 0));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), plan);

        assertThat(document.fewerThreadChanges()).isFalse();
        assertThat(PlanChain.run(document).plan()).isEqualTo(plan);
        assertThat(document.withFewerThreadChanges(true)).isNotEqualTo(document);
    }

    @Test
    void leavesThePlanAsItIsWhenNothingIsSaved() {
        StitchPlan plan = plan(line(RED, 0, 0, 5, 0), line(BLUE, 0, 10, 5, 10));

        assertThat(sorted(plan).plan()).isEqualTo(plan);
    }

    @Test
    void keepsAPartOnTopOfOneThatItCrosses() {
        keeps(line(BLUE, 2, -3, 2, 3));
    }

    /** Each hull is widened by 3 mm, so two lines up to 6 mm apart are one group. */
    @Test
    void movesPartsOnlyWhenTheyAreMoreThanSixMillimetersApart() {
        assertThat(Groups.of(List.of(line(RED, 0, 0, 5, 0), line(BLUE, 0, 5.99, 5, 5.99)))).containsExactly(0, 0);
        assertThat(Groups.of(List.of(line(RED, 0, 0, 5, 0), line(BLUE, 0, 6.01, 5, 6.01)))).containsExactly(0, 1);
        assertThat(Groups.of(List.of(line(RED, 0, 0, 5, 0), line(BLUE, 10.99, 0, 15, 0)))).containsExactly(0, 0);
        assertThat(Groups.of(List.of(line(RED, 0, 0, 5, 0), line(BLUE, 11.01, 0, 15, 0)))).containsExactly(0, 1);
        for (int tenth = -400; tenth <= 340; tenth++) {
            double x = tenth / 10.0;
            double next = (tenth + 60) / 10.0;
            assertThat(Groups.of(List.of(line(RED, x, 0, x, 0), line(BLUE, next, 0, next, 0))))
                    .as("two dots exactly 6 mm apart at %s", x).containsExactly(0, 0);
        }
    }

    /** Two parts of an L make a group whose hull spans the corner, and takes in a dot that is far from both. */
    @Test
    void joinsAPartThatOnlyTheHullOfAGroupTouches() {
        StitchBlock down = line(RED, 0, 0, 0, 40);
        StitchBlock across = line(BLUE, 0, 40, 40, 40);
        StitchBlock dot = line(GREEN, 18, 22, 19, 22);

        assertThat(Groups.of(List.of(down, dot))).containsExactly(0, 1);
        assertThat(Groups.of(List.of(down, across, dot))).containsExactly(0, 0, 0);
    }

    @Test
    void keepsAnEyeInsideOfASquareOfFourSidesInFourColors() {
        keepsOrderOfTheGroup(line(RED, 40, 0, 45, 0), line(BLUE, -10, -10, 10, -10), line(GREEN, 10, -10, 10, 10),
                line(YELLOW, 10, 10, -10, 10), line(OTHER_RED, -10, 10, -10, -10), line(RED, -0.5, 0, 0.5, 0));
    }

    @Test
    void keepsAnEyeOnAFilledAreaInsideOfTwoHalfCircles() {
        keepsOrderOfTheGroup(line(RED, 40, 0, 45, 0), arc(BLUE, 10, 0, 0.5), arc(GREEN, 10, 0.5, 1), fill(YELLOW, 7),
                line(RED, -0.5, 0, 0.5, 0));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.65, 0.7, 0.8})
    void keepsADetailThatAlmostTouchesTheOutlineAroundIt(double inward) {
        keepsOrderOfTheGroup(line(RED, 40, 0, 45, 0), arc(BLUE, 10, 0, 0.5), arc(GREEN, 10, 0.5, 1),
                line(RED, -0.5, 10 - inward, 0.5, 10 - inward));
    }

    /** Designers make the machine stop with a color for each step, and sew the eye on the fabric last. */
    @Test
    void keepsAnEyeInsideOfAnAppliqueOfThreeColors() {
        keepsOrderOfTheGroup(line(RED, 40, 0, 45, 0), outline(BLUE, 8), outline(GREEN, 7.8), outline(YELLOW, 8.2),
                line(RED, 0, 0, 3, 0));
    }

    @Test
    void keepsAnEyeInsideOfAnOutlineWithAGapOrOfSeparateStitches() {
        keepsOrderOfTheGroup(line(RED, 40, 0, 45, 0), gapped(BLUE, 8, 2.8), line(RED, 0, 0, 3, 0));
        List<Command> dashes = new ArrayList<>();
        for (int angle = 0; angle < 16; angle++) {
            double from = 2 * Math.PI * angle / 16;
            double to = from + 2 * Math.PI / 48;
            dashes.add(jump(8 * Math.cos(from), 8 * Math.sin(from)));
            dashes.add(stitch(8 * Math.cos(from), 8 * Math.sin(from)));
            dashes.add(stitch(8 * Math.cos(to), 8 * Math.sin(to)));
            dashes.add(new Command.Trim());
        }
        keepsOrderOfTheGroup(line(RED, 40, 0, 45, 0), new StitchBlock(BLUE, dashes), line(RED, 0, 0, 3, 0));
    }

    @ParameterizedTest
    @ValueSource(doubles = {2, 2.5, 3, 3.5, 4, 6, 10, 20})
    void keepsADetailInsideOfACircleThatSeveralPartsClose(double radius) {
        StitchBlock far = line(RED, 40, 0, 45, 0);
        keepsOrderOfTheGroup(far, arc(BLUE, radius, 0, 0.5), arc(GREEN, radius, 0.5, 1), line(RED, -0.5, 0, 0.5, 0));
        keepsOrderOfTheGroup(far, arc(BLUE, radius, 0, 0.25), arc(GREEN, radius, 0.25, 0.5),
                arc(BLUE, radius, 0.5, 0.75), arc(YELLOW, radius, 0.75, 1), line(RED, -0.5, 0, 0.5, 0));
        keepsOrderOfTheGroup(far, arc(BLUE, radius, 0, 0.5), arc(GREEN, radius, 0.5, 1),
                line(RED, 0, radius / 2, 0, radius));
    }

    /** Two designs side by side share their threads, and each keeps its own order. */
    @Test
    void sewsTwoDesignsThatLieApartWithTheThreadsTogether() {
        StitchPlan plan = plan(line(RED, 0, 0, 5, 0), line(BLUE, 2, -2, 2, 2), line(RED, 20, 0, 25, 0),
                line(BLUE, 22, -2, 22, 2));

        assertThat(sorted(plan).origins()).extracting(refs -> refs.stream().map(BlockRef::block).toList())
                .containsExactly(List.of(0, 2), List.of(1, 3));
    }

    @Test
    void keepsThreadsOfOneColorWithAnotherBrandApart() {
        StitchPlan plan = plan(line(RED, 0, 0, 5, 0), line(OTHER_RED, 0, 10, 5, 10));

        assertThat(sorted(plan).plan()).isEqualTo(plan);
    }

    @Test
    void countsTheThreadsThatThePersonChose() {
        StitchPlan plan = plan(line(RED, 0, 0, 5, 0), line(BLUE, 0, 10, 5, 10), line(OTHER_RED, 20, 0, 25, 0));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), plan).withFewerThreadChanges(true);
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();

        Stitched result = PlanChain.run(document.with(design.withThreads(Map.of(2, RED))));

        assertThat(result.plan().blocks()).extracting(StitchBlock::thread).containsExactly(RED, BLUE);
    }

    @Test
    void sewsTwoDesignsAsOneWithFewerThreadChanges() {
        StitchPlan design = plan(line(RED, 0, 0, 5, 0), line(BLUE, 2, -2, 2, 2));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), design)
                .add(PlanChainTest.file("b.pes"), design);
        ImportedDesign second = (ImportedDesign) document.objects().getLast();
        document = document.with(second.withTransform(second.transform().movedBy(20, 0)));

        assertThat(PlanChain.run(document).plan().threadChanges()).isEqualTo(3);
        assertThat(PlanChain.run(document.withFewerThreadChanges(true)).plan().threadChanges()).isEqualTo(1);
    }

    /**
     * A placement line, a stop to lay the fabric down, the stitches that hold it, a stop to trim it, and the cover.
     * What lies apart may join across the other colors, but never across a stop.
     */
    @Test
    void keepsTheStopsOfAnAppliqueAndNothingCrossesThem() {
        StitchPlan plan = plan(line(BLUE, 60, 0, 65, 0), outline(RED, 8), outline(RED, 7.8), outline(GREEN, 8.2),
                line(BLUE, 80, 0, 85, 0), line(GREEN, 100, 0, 105, 0));

        assertThat(sorted(plan).origins()).extracting(refs -> refs.stream().map(BlockRef::block).toList())
                .containsExactly(List.of(0), List.of(1), List.of(2), List.of(3, 5), List.of(4));
    }

    @Test
    void keepsAPartThatIsSewnBeforeTheFabricBeforeIt() {
        StitchPlan plan = plan(line(BLUE, 0, 0, 3, 0), outline(RED, 8), outline(RED, 7.8), line(BLUE, 30, 0, 35, 0));

        assertThat(sorted(plan).plan()).isEqualTo(plan);
    }

    @Test
    void comparesTheThreadsOfTheFileAndNotTheChosenOnes() {
        StitchPlan plan = plan(line(RED, 0, 0, 5, 0), line(BLUE, 0, 10, 5, 10), line(GREEN, 20, 0, 25, 0));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), plan).withFewerThreadChanges(true);
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();

        Document recolored = document.with(design.withThreads(Map.of(1, RED)));

        assertThat(Stops.kept(recolored)).isFalse();
        assertThat(PlanChain.run(recolored).plan().blocks()).hasSize(2);
    }

    @Test
    void keepsEveryStopOfAFileThatNamesNoThreads() {
        StitchPlan plan = plan(line(RED, 0, 0, 5, 0), line(BLUE, 0, 10, 5, 10), line(RED, 20, 0, 25, 0));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.dst", "dst"), plan).withFewerThreadChanges(true);

        assertThat(Stops.kept(document)).isTrue();
        assertThat(PlanChain.run(document).plan()).isEqualTo(plan);
    }

    /** The person asked for the fix, so the stop goes, but the parts stay on their side of it. */
    @Test
    void joinsAcrossAStopOnlyWhenAFixAsksForThat() {
        StitchPlan plan = plan(line(BLUE, 30, 0, 35, 0), outline(RED, 8), outline(RED, 7.8), line(BLUE, 0, 0, 3, 0));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), plan).withFewerThreadChanges(true);

        Document joined = document.withFixes(List.of(new Correction.JoinSameThread()));

        assertThat(Stops.kept(document)).isTrue();
        assertThat(Stops.kept(joined)).isFalse();
        assertThat(PlanChain.run(document).plan()).isEqualTo(plan);
        assertThat(PlanChain.run(joined).plan().blocks()).extracting(StitchBlock::thread)
                .containsExactly(BLUE, RED, BLUE);
    }

    /** A red line, something blue on it or beside it, and a red line far away: nothing may move. */
    private static void keeps(StitchBlock blue) {
        StitchBlock under = line(RED, 0, 0, 5, 0);
        StitchBlock over = line(RED, 0, 0, 5, 0);
        StitchPlan plan = plan(under, blue, over);

        assertThat(sorted(plan).plan()).isEqualTo(plan);
    }

    private static StitchPlan plan(StitchBlock... blocks) {
        return new StitchPlan(List.of(blocks));
    }

    private static StitchBlock line(ThreadColor thread, double fromX, double fromY, double toX, double toY) {
        return new StitchBlock(thread, List.of(jump(fromX, fromY), stitch(fromX, fromY), stitch(toX, toY)));
    }

    private static StitchBlock outline(ThreadColor thread, double half) {
        return new StitchBlock(thread, List.of(jump(-half, -half), stitch(-half, -half), stitch(half, -half),
                stitch(half, half), stitch(-half, half), stitch(-half, -half)));
    }

    /** The first part lies apart from the others, which are one group and stay in their order. */
    private static void keepsOrderOfTheGroup(StitchBlock... parts) {
        List<Integer> sewn = sorted(plan(parts)).origins().stream()
                .flatMap(List::stream)
                .map(BlockRef::block)
                .filter(block -> block > 0)
                .toList();

        assertThat(sewn).containsExactlyElementsOf(IntStream.range(1, parts.length).boxed().toList());
    }

    private static StitchBlock fill(ThreadColor thread, double half) {
        List<Command> rows = new ArrayList<>();
        rows.add(jump(-half, -half));
        for (int row = 0; row <= (int) (2 * half / 0.4); row++) {
            double y = -half + row * 0.4;
            rows.add(stitch(row % 2 == 0 ? -half : half, y));
            rows.add(stitch(row % 2 == 0 ? half : -half, y));
        }
        return new StitchBlock(thread, rows);
    }

    /** A piece of a circle around the middle, from one share of the way around to another. */
    private static StitchBlock arc(ThreadColor thread, double radius, double from, double to) {
        List<Command> commands = new ArrayList<>();
        int steps = 48;
        for (int i = 0; i <= steps; i++) {
            double angle = 2 * Math.PI * (from + (to - from) * i / steps);
            Point point = new Point(radius * Math.cos(angle), radius * Math.sin(angle));
            if (i == 0) {
                commands.add(new Command.Jump(point));
            }
            commands.add(new Command.Stitch(point));
        }
        return new StitchBlock(thread, commands);
    }

    /** A square outline whose start and end miss each other by the gap. */
    private static StitchBlock gapped(ThreadColor thread, double half, double gap) {
        return new StitchBlock(thread, List.of(jump(-half, -half), stitch(-half, -half), stitch(half, -half),
                stitch(half, half), stitch(-half, half), stitch(-half, -half + gap)));
    }

    private static Command jump(double x, double y) {
        return new Command.Jump(new Point(x, y));
    }

    private static Command stitch(double x, double y) {
        return new Command.Stitch(new Point(x, y));
    }
}
