// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class StitchwrenCliTest {
    @TempDir
    private Path directory;

    @Test
    void infoDescribesADesign() throws Exception {
        Result result = run("info", design("small.pes", 0, 20).toString());

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("Emma", "20.0 x 0.0 mm (0.79 x 0.00 in)", "Red", "Thread changes  0");
    }

    @Test
    void validateSaysWhyADesignDoesNotFit() throws Exception {
        Path good = design("good.pes", 0, 10);
        Path wide = design("wide.pes", -60, 60);

        assertThat(run("validate", good.toString()).exitCode()).isZero();
        Result result = run("validate", good.toString(), wide.toString());
        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("OK     good.pes", "ERROR  wide.pes", "OUTSIDE_FIELD", "120.0 x 0.0 mm");
    }

    @Test
    void convertGoesThroughDstAndBack() throws Exception {
        Path from = design("small.pes", -5, 5);
        Path dst = directory.resolve("small.dst");
        Path back = directory.resolve("back.PES");

        assertThat(run("convert", from.toString(), dst.toString()).exitCode()).isZero();
        assertThat(run("convert", dst.toString(), back.toString(), "--pes-form", "FULL").exitCode()).isZero();

        assertThat(DesignFiles.read(back).plan().blocks().getFirst().commands())
                .isEqualTo(DesignFiles.read(from).plan().blocks().getFirst().commands());
        assertThat(DesignFiles.read(back).name()).isEqualTo("back");
    }

    @Test
    void convertWritesNothingWhenTheDesignHasAnError() throws Exception {
        Path target = directory.resolve("out.pes");

        Result result = run("convert", design("wide.pes", -60, 60).toString(), target.toString());

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("Nothing was written.");
        assertThat(target).doesNotExist();
    }

    @Test
    void convertCountsTheStitchesThatTheFormatAdds() throws Exception {
        // A DST record moves at most 12.1 mm, so every one of these stitches becomes two.
        List<Command> commands = IntStream.range(0, 60_000)
                .<Command>mapToObj(i -> new Command.Stitch(new Point(i % 2 == 0 ? -10 : 10, 0))).toList();
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), commands)));
        Path from = Files.write(directory.resolve("long.pes"), new PesCodec().write(plan, new WriteOptions("")));
        Path target = directory.resolve("long.dst");

        assertThat(run("convert", from.toString(), directory.resolve("copy.pes").toString()).exitCode()).isZero();
        Result result = run("convert", from.toString(), target.toString());

        assertThat(result.output()).contains("Nothing was written.", "TOO_MANY_STITCHES");
        assertThat(target).doesNotExist();
        try (var files = Files.list(directory)) {
            assertThat(files).noneMatch(file -> file.toString().endsWith(".tmp"));
        }
    }

    @Test
    void validatePrintsTheOfferedFixAndTheSafeName() throws Exception {
        Result result = run("validate", design("Rose 1.pes", 40, 60).toString());

        assertThat(result.output()).contains("OUTSIDE_FIELD", "offered fix, applied by convert --fix: Center it",
                "UNSAFE_NAME", "Rose_1", "if that name is taken", "applied by convert --fix: Use a safe name");
    }

    @Test
    void convertWithFixCentersTheDesignAndSaysSo() throws Exception {
        Path target = directory.resolve("out.pes");

        Result result = run("convert", design("off.pes", 45, 55).toString(), target.toString(), "--fix");

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("fixed OUTSIDE_FIELD: Moved the design 50.0 mm left.");
        assertThat(DesignFiles.read(target).plan().bounds().orElseThrow().center().x()).isZero();
    }

    @Test
    void convertWithFixWritesNothingWhenAnErrorIsLeft() throws Exception {
        Path target = directory.resolve("out.pes");

        Result result = run("convert", design("wide.pes", -80, 80).toString(), target.toString(), "--fix");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("Nothing was written.", "OUTSIDE_FIELD");
        assertThat(target).doesNotExist();
    }

    @Test
    void convertWithFixUsesASafeNameAndReplacesNoOtherFile() throws Exception {
        Path from = design("small.pes", 0, 10);
        Path other = Files.writeString(directory.resolve("ROSE.PES"), "someone else's");

        Result result = run("convert", from.toString(), directory.resolve("Rosé.pes").toString(), "--fix");

        assertThat(result.output()).contains("fixed UNSAFE_NAME: Saved as Rose_2.pes");
        assertThat(DesignFiles.read(directory.resolve("Rose_2.pes")).name()).isEqualTo("Rose_2");
        assertThat(other).hasContent("someone else's");
    }

    @Test
    void convertWithoutFixKeepsTheNameAndSuggestsASafeOne() throws Exception {
        Path target = directory.resolve("My rose.pes");

        Result result = run("convert", design("small.pes", 0, 10).toString(), target.toString());

        assertThat(result.output()).contains("UNSAFE_NAME", "My_rose");
        assertThat(target).exists();
    }

    @Test
    void convertOffersToJoinThreadsWhenThereAreTooMany() throws Exception {
        ThreadColor black = new ThreadColor(0, "Black", "", "");
        StitchBlock block = new StitchBlock(black,
                List.of(new Command.Stitch(Point.ORIGIN), new Command.Stitch(new Point(2, 0))));
        Path from = Files.write(directory.resolve("many.dst"), new DstCodec()
                .write(new StitchPlan(Collections.nCopies(300, block)), new WriteOptions("")));
        Path target = directory.resolve("many.pes");

        Result refused = run("convert", from.toString(), target.toString());

        assertThat(refused.exitCode()).isEqualTo(1);
        assertThat(refused.output()).contains("Nothing was written.", "FORMAT_LIMIT", "299 thread changes");
        assertThat(target).doesNotExist();

    }

    @Test
    void joiningNeighborsWithTheSameThreadIsOfferedWhenItMakesTheDesignFit() throws Exception {
        StitchBlock block = new StitchBlock(new ThreadColor(0, "Black", "", ""),
                List.of(new Command.Stitch(Point.ORIGIN), new Command.Stitch(new Point(2, 0))));
        StitchPlan plan = new StitchPlan(Collections.nCopies(300, block));
        MachineProfile machine = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

        List<Finding> findings = DesignFiles.check(plan, new PesCodec(), "", machine);

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.code()).isEqualTo("FORMAT_LIMIT");
            assertThat(finding.message()).contains("299 thread changes and 1 different thread.");
            StitchPlan joined = finding.fix().orElseThrow().apply(plan);
            assertThat(joined.blocks()).hasSize(1);
            assertThat(DesignFiles.check(joined, new PesCodec(), "", machine)).isEmpty();
        });
    }

    @Test
    void theSewTestFilesHaveNoShortStitches() throws Exception {
        Path folder = directory.resolve("sewtest");
        assertThat(run("sewtest", "--out", folder.toString()).exitCode()).isZero();

        try (var files = Files.list(folder)) {
            for (Path file : files.filter(path -> path.toString().matches("(?i).*\\.(pes|dst)")).toList()) {
                assertThat(run("validate", file.toString()).output()).doesNotContain("SHORT_STITCH");
            }
        }
    }

    @Test
    void renderDrawsTheWholeField() throws Exception {
        assertThat(run("render", design("small.pes", 0, 10).toString(), "--scale", "2").exitCode()).isZero();

        var image = ImageIO.read(directory.resolve("small.png").toFile());
        assertThat(image.getWidth()).isEqualTo(220);
        assertThat(image.getHeight()).isEqualTo(220);
    }

    @Test
    void problemsAreExplainedWithoutAStackTrace() throws Exception {
        Path broken = Files.writeString(directory.resolve("broken.pes"), "#PES0001");

        assertThat(run("info", broken.toString()).output()).contains("at byte 8").doesNotContain("Exception");
        assertThat(run("info", directory.resolve("none.pes").toString()).output()).contains("There is no file");
        assertThat(run("info", directory.resolve("photo.jpg").toString()).output()).contains("photo.jpg", ".dst");
    }

    private Path design(String fileName, double fromX, double toX) throws Exception {
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0xED171F, "Red", "Brother", "5"),
                List.of(new Command.Jump(new Point(fromX, 0)), new Command.Stitch(new Point(fromX, 0)),
                        new Command.Stitch(new Point(toX, 0))))));
        return Files.write(directory.resolve(fileName), new PesCodec().write(plan, new WriteOptions("Emma")));
    }

    static Result run(String... args) {
        StringWriter output = new StringWriter();
        CommandLine commandLine = StitchwrenCli.commandLine();
        commandLine.setOut(new PrintWriter(output, true));
        commandLine.setErr(new PrintWriter(output, true));
        return new Result(commandLine.execute(args), output.toString());
    }

    record Result(int exitCode, String output) {
    }
}
