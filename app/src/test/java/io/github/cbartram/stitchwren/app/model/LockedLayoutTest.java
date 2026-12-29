// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What a layout with locks means for the window: old projects, and how often its plan is worked out. */
class LockedLayoutTest {
    @TempDir
    private Path folder;

    /** The project was written by version 0.4.1, with three designs, a fix and fewer thread changes. */
    @Test
    void aProjectOfVersion041OpensWithLocksAndHasNothingUnsaved() throws Exception {
        DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);

        designs.open(Files.write(folder.resolve("old.stitchwren"), resource("version-0.4.1.stitchwren")));

        assertThat(designs.unsavedChanges()).isEmpty();
        StitchPlan unfinished = PlanChain.runWithoutFinishing(designs.documentProperty().get()).plan();
        assertThat(new PesCodec().write(unfinished, new WriteOptions("version-0.4.1")))
                .isEqualTo(resource("version-0.4.1.pes"));
        assertThat(designs.planProperty().get().stitchCount()).isGreaterThan(unfinished.stitchCount());
        assertThat(designs.finishing().locks()).isPositive();
    }

    /** Asking whether something is unsaved only needs the order of sewing, which the shown plan holds. */
    @Test
    void asksAboutUnsavedChangesWithoutWorkingThePlanOutAgain() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        List<Runnable> background = new ArrayList<>();
        List<StitchBlock> blocks = new ArrayList<>();
        for (int part = 0; part < 30; part++) {
            List<Command> commands = new ArrayList<>(List.of(new Command.Jump(new Point(part, 0))));
            for (int i = 0; i < 300; i++) {
                commands.add(new Command.Stitch(new Point(part, i % 90 * 0.4)));
            }
            blocks.add(new StitchBlock(PecPalette.threads().get(part % 3), commands));
        }
        DesignViewModel designs = new DesignViewModel(_ -> new DecodedDesign(new StitchPlan(blocks), "", List.of()),
                background::add, Runnable::run, document -> {
                    runs.incrementAndGet();
                    return PlanChain.run(document);
                });
        Path file = Files.write(folder.resolve("rose.pes"), new byte[] {1});
        designs.open(file);
        run(background);
        designs.add(List.of(file));
        run(background);
        designs.setFewerThreadChanges(true);
        int before = runs.get();

        // While the plan is worked out, as when the window is closed then.
        assertThat(designs.unsavedChanges()).isPresent();
        assertThat(runs.get()).isEqualTo(before);
        run(background);

        assertThat(designs.unsavedChanges()).isPresent();
        assertThat(runs.get()).isEqualTo(before + 1);
    }

    private static void run(List<Runnable> background) {
        while (!background.isEmpty()) {
            background.removeFirst().run();
        }
    }

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = LockedLayoutTest.class.getResourceAsStream("/projects/" + name)) {
            return in.readAllBytes();
        }
    }
}
