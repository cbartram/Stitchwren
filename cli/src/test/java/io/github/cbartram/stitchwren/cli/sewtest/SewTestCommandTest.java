// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli.sewtest;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class SewTestCommandTest {
    @TempDir
    private static Path directory;

    @BeforeAll
    static void writeTheFiles() {
        assertThat(new CommandLine(new SewTestCommand()).execute("--out", directory.toString())).isZero();
    }

    @Test
    void everyFileHasAPictureAndPassesValidation() throws Exception {
        for (SewTest test : SewTest.all()) {
            assertThat(directory.resolve("pictures").resolve(test.name() + ".png")).isNotEmptyFile();
            assertThat(PlanValidator.validate(read(test.name() + "." + test.extension()),
                    MachineProfiles.load(MachineProfiles.DEFAULT_ID))).as(test.name()).isEmpty();
        }
        assertThat(SewTest.all()).hasSize(11);
    }

    @Test
    void theFirstTwoTestsDifferOnlyInTheirForm() throws Exception {
        assertThat(read("T2_FULL.pes")).isEqualTo(read("T1_FLIP.pes"));
        assertThat(Files.size(directory.resolve("T2_FULL.pes")))
                .isGreaterThan(Files.size(directory.resolve("T1_FLIP.pes")));
    }

    @Test
    void theSizesAreExact() throws Exception {
        assertThat(read("T1_FLIP.pes").bounds().orElseThrow().height()).isEqualTo(40);
        assertThat(read("T3_EDGE.pes").bounds()).contains(new Bounds(-50, -50, 50, 50));
        assertThat(read("T4_EDGE99.pes").bounds()).contains(new Bounds(-49.5, -49.5, 49.5, 49.5));
        assertThat(read("T5_OFFSET.pes").bounds()).contains(new Bounds(22.5, -7.5, 37.5, 7.5));
        assertThat(read("T8_LARGE.pes").stitchCount()).isEqualTo(99_000);
    }

    @Test
    void trimsAreInTheUpperRowOnly() throws Exception {
        List<Command> commands = read("T6_TRIM.pes").blocks().getFirst().commands();

        assertThat(commands).filteredOn(Command.Jump.class::isInstance).hasSize(6);
        assertThat(commands).filteredOn(Command.Trim.class::isInstance).hasSize(3);
        assertThat(commands.subList(commands.lastIndexOf(new Command.Trim()), commands.size()))
                .filteredOn(Command.Jump.class::isInstance).containsExactly(
                        new Command.Jump(new Point(-17.5, 7.5)), new Command.Jump(new Point(-2.5, 7.5)),
                        new Command.Jump(new Point(12.5, 7.5)));
    }

    /** The designs of T10 and T11 have no locks of their own, so these are the ones of the app. */
    @Test
    void theCombinedDesignsHaveTheLocksAndTrimsOfTheApp() throws Exception {
        List<StitchBlock> same = read("T10_SAME.pes").blocks();
        List<StitchBlock> two = read("T11_TWO.pes").blocks();

        assertThat(same).hasSize(1);
        assertThat(same.getFirst().commands()).filteredOn(Command.Trim.class::isInstance).hasSize(4);
        // Four lines of five stitches, a lock at each end of the four designs, and the line without locks.
        assertThat(same.getFirst().stitchCount()).isEqualTo(5 * 5 + 8 * 4);
        assertThat(two).hasSize(4);
        assertThat(two).flatExtracting(StitchBlock::commands).filteredOn(Command.Trim.class::isInstance).hasSize(1);
        assertThat(two.stream().mapToInt(StitchBlock::stitchCount).sum()).isEqualTo(4 * 5 + 8 * 4);
    }

    @Test
    void theTwelveBarsAllHaveDifferentThreads() throws Exception {
        assertThat(read("T7_COLORS.pes").blocks()).hasSize(12)
                .extracting(StitchBlock::thread).doesNotHaveDuplicates();
    }

    @Test
    void noHoleIsUsedMoreThanFourTimes() throws Exception {
        for (SewTest test : SewTest.all()) {
            Map<Command, Long> holes = read(test.name() + "." + test.extension()).blocks().stream()
                    .flatMap(block -> block.commands().stream()).filter(Command.Stitch.class::isInstance)
                    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
            assertThat(Collections.max(holes.values())).as(test.name())
                    .isLessThanOrEqualTo(test.name().equals("T8_LARGE") ? 1 : 4);
        }
    }

    @Test
    void everyJumpLandsWithAStitch() {
        for (SewTest test : SewTest.all()) {
            for (StitchBlock block : test.plan().blocks()) {
                List<Command> commands = block.commands();
                for (int i = 0; i < commands.size(); i++) {
                    if (commands.get(i) instanceof Command.Jump(Point to)) {
                        assertThat(commands.get(i + 1)).as(test.name()).isEqualTo(new Command.Stitch(to));
                    }
                }
            }
        }
    }

    private static StitchPlan read(String fileName) throws Exception {
        return DesignFiles.read(directory.resolve(fileName)).plan();
    }
}
