// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.library.Thumbnailer;
import io.github.cbartram.stitchwren.app.print.PaperSize;
import io.github.cbartram.stitchwren.app.print.PrintViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.watch.SewOrder;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Watching changes only what the hoop shows. Everything else takes the whole design, also while it plays. */
class WholeDesignWhileWatchingTest {
    @TempDir
    private Path folder;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
    private WatchViewModel watch;

    /** Stitch, stitch, trim, jump, stitch, stitch, in two threads. */
    private static StitchPlan plan() {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int part = 0; part < 2; part++) {
            double top = part * 6;
            blocks.add(new StitchBlock(new ThreadColor(part == 0 ? 0x0A55A3 : 0xED171F, "", "", ""), List.of(
                    new Command.Jump(new Point(0, top)), new Command.Stitch(new Point(0, top)),
                    new Command.Stitch(new Point(3, top)), new Command.Trim(), new Command.Jump(new Point(8, top)),
                    new Command.Stitch(new Point(8, top)), new Command.Stitch(new Point(11, top + 2)))));
        }
        return new StitchPlan(blocks);
    }

    @BeforeEach
    void open() throws Exception {
        designs.open(Files.write(folder.resolve("two.pes"), new PesCodec().write(plan(), new WriteOptions("two"))));
        watch = new WatchViewModel(designs.planProperty(), designs.documentProperty());
    }

    private void watchHalfWay() {
        watch.moveTo(watch.stitches() / 2);
        watch.toggle(WatchViewModel.Direction.FORWARD);
        assertThat(watch.watching()).isTrue();
    }

    private byte[] saved(ExportViewModel.Format format, String name) throws IOException {
        ExportViewModel export = new ExportViewModel(designs, machines, new ExportSendTest.NoDrives(), Disk.system(),
                Runnable::run, Runnable::run, Runnable::run);
        Path into = Files.createDirectory(folder.resolve(name));
        export.start();
        export.select(new ExportViewModel.Destination.Folder(into));
        export.formatProperty().set(format);
        export.save();
        return Files.readAllBytes(into.resolve(export.fileNameProperty().get()));
    }

    @Test
    void theSavedFilesHoldTheWholeDesign() throws Exception {
        byte[] pes = saved(ExportViewModel.Format.PES, "whole-pes");
        byte[] dst = saved(ExportViewModel.Format.DST, "whole-dst");

        watchHalfWay();

        assertThat(saved(ExportViewModel.Format.PES, "watched-pes")).isEqualTo(pes);
        assertThat(saved(ExportViewModel.Format.DST, "watched-dst")).isEqualTo(dst);
        assertThat(watch.watching()).isTrue();
    }

    @Test
    void theProjectHoldsTheWholeDesign() throws Exception {
        ProjectViewModel projects = new ProjectViewModel(designs, new SettingsStore(Optional.empty()), Disk.system(),
                new ExportSendTest.NoDrives(), Runnable::run, Runnable::run);
        int all = designs.planProperty().get().stitchCount();
        watchHalfWay();

        projects.save(folder.resolve("work.stitchwren"), Set.of(), _ -> { });

        DesignViewModel again = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
        again.open(folder.resolve("work.stitchwren"));
        assertThat(again.planProperty().get().stitchCount()).isEqualTo(all);
    }

    @Test
    void thePrintedPageThumbnailsFactsAndChecksAreThoseOfTheWholeDesign() throws Exception {
        PrintViewModel.Template whole = template();
        DesignFactsViewModel facts = new DesignFactsViewModel(designs, machines, Runnable::run, Runnable::run);
        Object found = facts.findingsProperty().get();
        Object listed = facts.factsProperty().get();

        watchHalfWay();

        PrintViewModel.Template page = template();
        assertThat(page.pages()).isEqualTo(whole.pages());
        assertThat(pixels(page.picture())).isEqualTo(pixels(whole.picture()));
        DesignFactsViewModel while_ = new DesignFactsViewModel(designs, machines, Runnable::run, Runnable::run);
        assertThat(while_.findingsProperty().get()).isEqualTo(found);
        assertThat(while_.factsProperty().get()).isEqualTo(listed);
        assertThat(while_.checkedPlanProperty().get()).isSameAs(designs.planProperty().get());
        // A thumbnail is drawn from a file, and the file is the whole design.
        saved(ExportViewModel.Format.PES, "for-thumbnail");
        StitchPlan inFile = DesignFiles.read(folder.resolve("for-thumbnail/two.pes")).plan();
        assertThat(Thumbnailer.small(inFile, 96)).isPresent();
        assertThat(inFile.stitchCount()).isEqualTo(designs.planProperty().get().stitchCount());
    }

    private PrintViewModel.Template template() {
        PrintViewModel print = new PrintViewModel(designs, machines,
                (text, size, _) -> text.length() * size / 2, Runnable::run, Runnable::run, PaperSize.A4);
        print.start();
        PrintViewModel.Template template = print.templateProperty().get();
        print.stop();
        return template;
    }

    private static int[] pixels(BufferedImage picture) {
        return picture.getRGB(0, 0, picture.getWidth(), picture.getHeight(), null, 0, picture.getWidth());
    }

    @Test
    void trimsAndJumpsAreWhereATurnedAndMirroredDesignHasThem() {
        var design = designs.documentProperty().get().objects().getFirst().id();
        designs.transform("Turn", Map.of(design, new Transform(2_000, -3_000, 90_000, true, 1)));
        StitchPlan turned = designs.planProperty().get();
        List<Point> stitches = new ArrayList<>();
        List<Point> jumpedTo = new ArrayList<>();
        turned.blocks().forEach(block -> block.commands().forEach(command -> {
            if (command instanceof Command.Stitch(Point to)) {
                stitches.add(to);
            } else if (command instanceof Command.Jump(Point to) && !stitches.isEmpty()) {
                jumpedTo.add(to);
            }
        }));

        SewOrder sews = watch.order();

        assertThat(sews.trims()).isNotEmpty()
                .allSatisfy(trim -> assertThat(trim.at()).isEqualTo(stitches.get(trim.after() - 1)));
        List<Point> drawn = new ArrayList<>();
        for (int at = 1; at <= sews.stitches(); at++) {
            sews.jumpsOfPartAt(at, 20).forEach(jump -> {
                if (!drawn.contains(jump.to())) {
                    drawn.add(jump.to());
                }
            });
        }
        assertThat(drawn).isNotEmpty().containsExactlyElementsOf(jumpedTo.stream().distinct().toList());
    }
}
