// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignFixTest {
    @TempDir
    private Path folder;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final ThreadColor red = PecPalette.threads().get(4);
    private final ThreadColor blue = PecPalette.threads().get(1);
    private final ThreadColor yellow = PecPalette.threads().get(12);

    /** A block that sews nothing between two that do, far enough right that the design has to move. */
    @BeforeEach
    void open() throws Exception {
        StitchPlan plan = new StitchPlan(List.of(sewn(red, 40), new StitchBlock(yellow, List.of()), sewn(blue, 60)));
        Path file = Files.write(folder.resolve("wide.pes"), new PesCodec().write(plan, new WriteOptions("wide")));
        designs.open(file);
    }

    @Test
    void appliesAFixOnlyToThePlanThatWasChecked() {
        StitchPlan checked = shown();
        Finding outside = finding("OUTSIDE_FIELD");
        designs.recolorBlock(0, yellow);

        assertThat(designs.applyFix(outside, checked)).isFalse();
        assertThat(designs.applyFix(outside, shown())).isTrue();
        assertThat(codes()).doesNotContain("OUTSIDE_FIELD");
    }

    @Test
    void resettingAndChangingColorsKeepsTheFix() {
        designs.recolorBlock(0, yellow);
        designs.applyFix(finding("OUTSIDE_FIELD"), shown());

        designs.resetColors();

        assertThat(codes()).doesNotContain("OUTSIDE_FIELD");
        assertThat(shown().blocks().getFirst().thread()).isEqualTo(red);
        designs.recolorBlock(0, blue);
        assertThat(codes()).doesNotContain("OUTSIDE_FIELD");
    }

    @Test
    void fixesAndThreadsAreUndoneInTheOrderTheyWereMade() {
        designs.applyFix(finding("OUTSIDE_FIELD"), shown());
        designs.recolorBlock(0, yellow);

        designs.undo();

        assertThat(codes()).doesNotContain("OUTSIDE_FIELD");
        assertThat(shown().blocks().getFirst().thread()).isEqualTo(red);
        designs.undo();
        assertThat(codes()).contains("OUTSIDE_FIELD");
        assertThat(designs.fixedProperty().get()).isEmpty();
    }

    @Test
    void changesTheRightBlockAfterOneWasRemoved() {
        designs.applyFix(finding("EMPTY_BLOCK"), shown());
        assertThat(shown().blocks()).hasSize(2);

        designs.recolorBlock(1, yellow);

        assertThat(shown().blocks()).extracting(StitchBlock::thread).containsExactly(red, yellow);
        designs.undo();
        designs.undo();
        assertThat(shown().blocks()).extracting(StitchBlock::thread).containsExactly(red, yellow, blue);
    }

    /** More blocks than a PES file holds, in pairs of one thread, so joining the pairs makes it fit. */
    @Test
    void changesTheRightBlocksAfterBlocksWereJoined() throws Exception {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            blocks.add(sewn(i / 2 % 2 == 0 ? red : blue, 0));
        }
        Path file = Files.write(folder.resolve("many.dst"),
                new DstCodec().write(new StitchPlan(blocks), new WriteOptions("many")));
        designs.open(file);
        for (int i = 0; i < 300; i++) {
            designs.recolorBlock(i, blocks.get(i).thread());
        }
        StitchPlan read = shown();
        Finding tooMany = DesignFiles.check(read, new PesCodec(), "many",
                MachineProfiles.load(MachineProfiles.DEFAULT_ID)).stream()
                .filter(finding -> finding.code().equals("FORMAT_LIMIT")).findFirst().orElseThrow();

        assertThat(designs.applyFix(tooMany, read)).isTrue();
        assertThat(shown().blocks()).hasSize(150);
        designs.recolorBlock(1, yellow);

        assertThat(shown().blocks()).hasSize(150);
        assertThat(shown().blocks()).extracting(StitchBlock::thread).startsWith(red, yellow, red, blue);
        designs.undo();
        designs.undo();
        assertThat(shown().blocks()).hasSize(300);
        assertThat(shown().blocks()).extracting(StitchBlock::thread).startsWith(red, red, blue, blue, red);
    }

    @Test
    void anotherDesignStartsWithoutFixes() {
        designs.applyFix(finding("OUTSIDE_FIELD"), shown());

        designs.open(folder.resolve("wide.pes"));

        assertThat(designs.fixedProperty().get()).isEmpty();
        assertThat(codes()).contains("OUTSIDE_FIELD");
    }

    private StitchPlan shown() {
        return designs.planProperty().get();
    }

    private List<Finding> findings() {
        return PlanValidator.validate(shown(), MachineProfiles.load(MachineProfiles.DEFAULT_ID));
    }

    private List<String> codes() {
        return findings().stream().map(Finding::code).toList();
    }

    private Finding finding(String code) {
        return findings().stream().filter(finding -> finding.code().equals(code)).findFirst().orElseThrow();
    }

    private static StitchBlock sewn(ThreadColor thread, double x) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(x, 0)));
        for (int i = 0; i < 10; i++) {
            commands.add(new Command.Stitch(new Point(x + i % 2 * 3, i)));
        }
        return new StitchBlock(thread, commands);
    }
}
