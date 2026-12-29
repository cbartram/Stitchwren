// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.rules.Locks;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FinishTest {
    private static final ThreadColor RED = RandomParts.THREADS.get(0);
    private static final ThreadColor BLUE = RandomParts.THREADS.get(1);

    @Test
    void locksBothEndsOfEachOfTwoDesignsAndTrimsBetweenThem() {
        Stitched result = PlanChain.run(two(line(RED, 0, 0, 30, 0), line(RED, 100, 0, 130, 0)));

        assertThat(result.plan().blocks().getFirst().commands()).containsExactly(jump(0, 0), stitch(0, 0),
                stitch(6, 0), stitch(0, 0), stitch(6, 0), stitch(0, 0),
                stitch(30, 0), stitch(24, 0), stitch(30, 0), stitch(24, 0), stitch(30, 0), new Command.Trim());
        assertThat(result.plan().blocks().get(1).commands()).startsWith(jump(100, 0), stitch(100, 0),
                stitch(106, 0), stitch(100, 0), stitch(106, 0), stitch(100, 0), stitch(130, 0));
        assertThat(result.finishing()).isEqualTo(new Finishing(4, 1, 0));
    }

    @Test
    void cutsNothingForAShortWayButStillLocksAtAThreadChange() {
        Stitched result = PlanChain.run(two(line(RED, 0, 0, 30, 0), line(BLUE, 50, 0, 80, 0)));

        assertThat(result.finishing()).isEqualTo(new Finishing(4, 0, 0));
        assertThat(result.plan().blocks()).flatExtracting(StitchBlock::commands)
                .doesNotContain(new Command.Trim());
    }

    /** Back and forth as the test files have it, half a stitch, several tiny stitches, and our own. */
    @ParameterizedTest
    @ValueSource(strings = {"0,0 6,0 12,0 6,0 0,0", "0,0 12,0 25,0 12,0 0,0", "0,0 2,0 0,0 2,0 0,0",
        "0,0 6,0 0,0 6,0 0,0"})
    void addsNothingToAnEndThatIsLocked(String lock) {
        List<Point> start = points(lock);
        List<Command> commands = new ArrayList<>(List.of(new Command.Jump(start.getFirst())));
        start.forEach(point -> commands.add(new Command.Stitch(point)));
        commands.add(stitch(60, 30));
        commands.add(stitch(90, 30));
        start.reversed().forEach(point -> commands.add(new Command.Stitch(new Point(point.x() + 12, point.y() + 3))));
        StitchBlock locked = new StitchBlock(RED, commands);

        Stitched result = PlanChain.run(two(locked, line(BLUE, 200, 200, 230, 200)));

        assertThat(result.plan().blocks().getFirst().commands()).startsWith(commands.toArray(Command[]::new))
                .hasSize(commands.size() + 1).last().isEqualTo(new Command.Trim());
        assertThat(result.finishing().locks()).isEqualTo(2);
    }

    /**
     * A triangle, a star, one back stitch, three tiny stitches back and forth, and short stitches that only go forward
     * may hold nothing for sure. A second lock does no harm.
     */
    @ParameterizedTest
    @ValueSource(strings = {"0,0 7,0 4,5 0,0 20,0", "0,0 6,0 0,0 0,6 0,0 -6,0 0,0", "0,0 8,0 0,0 25,0",
        "0,0 2,0 0,0 2,0", "0,0 1,0 2,0 3,0 4,0 5,0", "0,0 2,0 4,0 6,0 8,0 10,0"})
    void locksAnEndThatMayBeOpen(String start) {
        assertThat(Locks.locked(points(start))).isFalse();
    }

    /** A jump of 0.1 mm is too short to be snipped, so the thread goes on and the lock goes across it. */
    @Test
    void locksAStartThatATinyJumpFollows() {
        List<Command> commands = new ArrayList<>(List.of(jump(0, 0), stitch(0, 0), jump(1, 0)));
        for (int x = 26; x <= 201; x += 25) {
            commands.add(stitch(x, 0));
        }

        Stitched result = PlanChain.run(two(new StitchBlock(RED, commands), line(RED, 0, 200, 60, 200)));

        assertThat(result.plan().blocks().getFirst().commands()).startsWith(jump(0, 0), stitch(0, 0), stitch(6, 0),
                stitch(0, 0), stitch(6, 0), stitch(0, 0), jump(1, 0), stitch(26, 0));
        assertThat(result.finishing()).isEqualTo(new Finishing(4, 1, 0));
    }

    /** A single needle point before a long jump holds nothing, so the line behind the jump gets the lock. */
    @Test
    void handsTheLockOfASingleNeedlePointOnAcrossAJump() {
        StitchBlock dotFirst = new StitchBlock(RED, List.of(jump(0, 0), stitch(0, 0), jump(100, 0), stitch(100, 0),
                stitch(130, 0)));

        Stitched result = PlanChain.run(two(dotFirst, line(RED, 0, 200, 60, 200)));

        assertThat(result.plan().blocks().getFirst().commands()).startsWith(jump(0, 0), stitch(0, 0), jump(100, 0),
                stitch(100, 0), stitch(106, 0), stitch(100, 0));
        assertThat(result.finishing().open()).isZero();
    }

    /** From the start of this part the needle never gets 0.4 mm away, and from its end it does. */
    @Test
    void locksATinyPartFromTheSideThatCanHoldALock() {
        StitchBlock tiny = new StitchBlock(RED, List.of(jump(0, 0), stitch(0, 0), stitch(3, 0), stitch(-2, 0)));

        Stitched result = PlanChain.run(two(tiny, line(RED, 0, 200, 60, 200)));

        assertThat(result.finishing()).isEqualTo(new Finishing(3, 1, 0));
        assertThat(result.plan().blocks().getFirst().stitchCount()).isEqualTo(3 + 4);
    }

    /** With room for two locks, the two ends where the thread is cut get them before the ends of a short way. */
    @Test
    void locksTheEndsBehindTheLongestWaysFirst() {
        Document document = two(line(RED, 0, 0, 100, 0), line(RED, 120, 0, 220, 0));
        Stitched before = OptimizeProperties.unfinished(document);

        Stitched result = new Finish(before.plan().stitchCount() + 8, false).apply(before, document);

        assertThat(result.finishing()).isEqualTo(new Finishing(2, 0, 2));
        assertThat(result.plan().blocks().getFirst().commands()).startsWith(jump(0, 0), stitch(0, 0), stitch(6, 0))
                .endsWith(stitch(100, 0));
        assertThat(result.plan().blocks().get(1).commands()).startsWith(jump(120, 0), stitch(120, 0), stitch(220, 0),
                stitch(214, 0));
    }

    /** A zigzag 2 mm wide with 0.3 mm from row to row, at half its size. */
    @Test
    void locksBothEndsOfANarrowSatinAtHalfItsSize() {
        assertSatinLocked(20, 1.5);
    }

    @ParameterizedTest
    @CsvSource({"16,1.5", "16,1.75", "16,2", "20,1.5", "20,1.75", "20,2", "28,1.5", "28,1.75", "28,2"})
    void locksBothEndsOfADenseNarrowSatin(int width, double row) {
        assertSatinLocked(width, row);
    }

    /** Running stitches of 1 mm at a fifth of their size only go forward. */
    @Test
    void locksBothEndsOfATinyRun() {
        List<Command> commands = new ArrayList<>(List.of(jump(0, 0)));
        for (int x = 0; x <= 300; x += 10) {
            commands.add(stitch(x, 0));
        }
        Document document = two(new StitchBlock(RED, commands), line(RED, 0, 200, 60, 200));
        ImportedDesign first = (ImportedDesign) document.objects().getFirst();

        Stitched result = PlanChain.run(document.with(first.withTransform(new Transform(0, 0, 0, false, 0.2))));

        assertThat(result.finishing().locks()).isEqualTo(4);
    }

    /**
     * A zigzag of 60 points at half its size, in steps of 0.1 mm: {@code width} wide as drawn, and {@code step} of them
     * from each point to the next, which is the space between the rows of one side as sewn.
     */
    private static void assertSatinLocked(int width, double step) {
        List<Command> commands = new ArrayList<>(List.of(jump(0, 0)));
        for (int i = 0; i < 60; i++) {
            commands.add(stitch((int) Math.round(i * step), i % 2 == 0 ? 0 : width));
        }
        Document document = two(new StitchBlock(RED, commands), line(RED, 0, 200, 60, 200));
        ImportedDesign first = (ImportedDesign) document.objects().getFirst();

        Stitched result = PlanChain.run(document.with(first.withTransform(new Transform(0, 0, 0, false, 0.5))));

        assertThat(result.finishing().locks()).isEqualTo(4);
    }

    @Test
    void sewsOnWhereAPartBeginsWhereTheOneBeforeWithItsThreadEnds() {
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), new StitchPlan(List.of(
                line(RED, 0, 0, 100, 0), line(BLUE, 0, 300, 100, 300), line(RED, 100, 0, 200, 0))))
                .withFewerThreadChanges(true);

        Stitched result = PlanChain.run(document);

        assertThat(result.plan().blocks().getFirst().commands()).containsSubsequence(stitch(100, 0), jump(100, 0),
                stitch(100, 0), stitch(200, 0));
        // The one cut is at the end of the block, before the thread change.
        List<Command> red = result.plan().blocks().getFirst().commands();
        assertThat(red.indexOf(new Command.Trim())).isEqualTo(red.size() - 1);
        assertThat(result.plan().blocks().getFirst().stitchCount()).isLessThanOrEqualTo(4 + 2 * 4);
    }

    @Test
    void locksBothPartsThatTouchWithAnotherThread() {
        Stitched result = PlanChain.run(two(line(RED, 0, 0, 100, 0), line(BLUE, 100, 0, 200, 0)));

        assertThat(result.finishing()).isEqualTo(new Finishing(4, 0, 0));
    }

    /** The part that sews nothing moves between red and blue, which followed each other in the file. */
    @Test
    void looksPastAPartThatSewsNothing() {
        StitchBlock red = line(RED, 0, 0, 100, 0);
        StitchBlock blue = line(BLUE, 0, 300, 100, 300);
        StitchBlock green = line(RandomParts.THREADS.get(3), 0, 400, 100, 400);
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), new StitchPlan(List.of(red, blue,
                new StitchBlock(RED, List.of()), green))).withFewerThreadChanges(true);

        Stitched result = PlanChain.run(document);

        assertThat(result.origins()).extracting(refs -> refs.getFirst().block()).containsExactly(0, 1, 3);
        assertThat(result.plan().blocks()).containsExactly(red, blue, green);
    }

    /** A running stitch, a satin, and a narrow satin whose rows are close together. */
    @Test
    void takesNeitherALineNorASatinForALock() {
        assertThat(Locks.locked(points("0,0 25,0 50,0 75,0 100,0"))).isFalse();
        assertThat(Locks.locked(points("0,0 2,8 4,0 6,8 8,0 10,8"))).isFalse();
        assertThat(Locks.locked(points("0,0 10,1 0,4 10,5 0,8 10,9"))).isFalse();
        assertThat(Locks.locked(points("0,0 0,0 25,0 50,0"))).isFalse();
    }

    @Test
    void keepsTheLocksInsideOfTheFieldInItsCorners() {
        Document document = two(line(RED, -500, -500, -470, -500), line(BLUE, 500, 500, 500, 470));

        StitchPlan plan = PlanChain.run(document).plan();

        assertThat(HoopFit.inside(plan, MachineProfiles.load(MachineProfiles.DEFAULT_ID))).isTrue();
        assertThat(plan.stitchCount()).isEqualTo(4 + 16);
    }

    @Test
    void givesATinyPartOneLockAndAPartWithoutALineNone() {
        Stitched tiny = PlanChain.run(two(line(RED, 0, 0, 8, 0), line(BLUE, 200, 0, 230, 0)));
        Stitched dot = PlanChain.run(two(line(RED, 0, 0, 2, 0), line(BLUE, 200, 0, 230, 0)));

        assertThat(tiny.finishing()).isEqualTo(new Finishing(3, 1, 0));
        assertThat(tiny.plan().blocks().getFirst().commands()).containsExactly(jump(0, 0), stitch(0, 0),
                stitch(6, 0), stitch(0, 0), stitch(6, 0), stitch(0, 0), stitch(8, 0), new Command.Trim());
        assertThat(dot.finishing()).isEqualTo(new Finishing(2, 1, 0));
        assertThat(dot.plan().blocks().getFirst().stitchCount()).isEqualTo(2);
    }

    @Test
    void locksBothSidesWhereAFixJoinsTwoPartsAndGivesAFarOneItsJump() {
        StitchBlock far = new StitchBlock(RED, List.of(stitch(200, 0), stitch(230, 0)));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"),
                new StitchPlan(List.of(line(RED, 0, 0, 30, 0), far)));

        Stitched result = PlanChain.run(document.withFixes(List.of(new Correction.JoinSameThread())));

        assertThat(result.plan().blocks().getFirst().commands()).containsSubsequence(stitch(30, 0), stitch(24, 0),
                stitch(30, 0), new Command.Trim(), jump(200, 0), stitch(200, 0), stitch(206, 0), stitch(200, 0));
        assertThat(result.finishing()).isEqualTo(new Finishing(2, 1, 0));
    }

    @Test
    void locksTheSidesOfAJumpThatTheSplitMade() {
        StitchBlock block = new StitchBlock(RED, List.of(stitch(0, 0), stitch(30, 0), new Command.Trim(),
                stitch(330, 0), stitch(360, 0)));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), new StitchPlan(List.of(block)));

        Stitched result = PlanChain.run(document.withFixes(List.of(new Correction.SplitLongStitches())));

        assertThat(result.finishing()).isEqualTo(new Finishing(2, 0, 0));
        assertThat(result.plan().blocks().getFirst().commands()).startsWith(stitch(0, 0), stitch(30, 0),
                stitch(24, 0), stitch(30, 0), stitch(24, 0), stitch(30, 0), new Command.Trim(), jump(330, 0),
                stitch(330, 0), stitch(336, 0));
    }

    @Test
    void leavesOneDesignAsItIsHoweverItIsMoved() {
        StitchPlan plan = new StitchPlan(List.of(line(RED, 0, 0, 30, 0), line(BLUE, 100, 0, 130, 0)));
        Document document = Document.EMPTY.add(PlanChainTest.file("a.pes"), plan,
                new Transform(5_000, 0, 90_000, true, 1.2));

        assertThat(PlanChain.run(document)).isEqualTo(OptimizeProperties.unfinished(document));
        assertThat(PlanChain.run(document.withFixes(List.of(new Correction.FitInField(100, 100, true)))).finishing())
                .isEqualTo(Finishing.NONE);
    }

    @Test
    void addsNoLockThatTheMachineHasNoRoomFor() {
        Document document = two(line(RED, 0, 0, 30, 0), line(BLUE, 100, 0, 130, 0));
        Stitched before = OptimizeProperties.unfinished(document);

        Stitched result = new Finish(before.plan().stitchCount() + 9, false).apply(before, document);

        assertThat(result.finishing()).isEqualTo(new Finishing(2, 1, 2));
        assertThat(result.plan().stitchCount()).isEqualTo(before.plan().stitchCount() + 8);
        assertThat(new Finish(before.plan().stitchCount() + 9, false).apply(result, document).plan())
                .isEqualTo(result.plan());
    }

    private static Document two(StitchBlock one, StitchBlock other) {
        return Document.EMPTY.add(PlanChainTest.file("a.pes"), new StitchPlan(List.of(one)))
                .add(PlanChainTest.file("b.pes"), new StitchPlan(List.of(other)));
    }

    /** A jump to the first point and a line to the second, in steps of 0.1 mm. */
    private static StitchBlock line(ThreadColor thread, int fromX, int fromY, int toX, int toY) {
        return new StitchBlock(thread, List.of(jump(fromX, fromY), stitch(fromX, fromY), stitch(toX, toY)));
    }

    /** Points written as "x,y x,y", in steps of 0.1 mm. */
    private static List<Point> points(String text) {
        List<Point> points = new ArrayList<>();
        for (String pair : text.split(" ")) {
            String[] both = pair.split(",");
            points.add(point(Integer.parseInt(both[0]), Integer.parseInt(both[1])));
        }
        return points;
    }

    private static Point point(int x, int y) {
        return new Point(x / 10.0, y / 10.0);
    }

    private static Command jump(int x, int y) {
        return new Command.Jump(point(x, y));
    }

    private static Command stitch(int x, int y) {
        return new Command.Stitch(point(x, y));
    }
}
