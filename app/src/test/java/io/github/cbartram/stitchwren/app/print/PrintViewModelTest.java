// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.ArrayDeque;
import java.util.Queue;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PrintViewModelTest {
    @TempDir
    Path folder;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final MachineViewModel machines = new MachineViewModel(MachineProfiles.load("brother-se700"));
    private final PrintViewModel model = new PrintViewModel(designs, machines, Designs.MEASURE, Runnable::run,
            Runnable::run, PaperSize.A4);
    private final FakePrinter printer = new FakePrinter();

    @BeforeEach
    void open() throws Exception {
        Path file = Files.write(folder.resolve("rose.pes"),
                new PesCodec().write(Designs.rectangle(-20, -20, 20, 20, 2), new WriteOptions("rose")));
        designs.open(file);
        model.start();
    }

    @Test
    void neverShowsOrPrintsAPlanThatIsOlderThanTheDesign() throws Exception {
        Queue<Runnable> waiting = new ArrayDeque<>();
        DesignViewModel large = new DesignViewModel(DesignFiles::read, waiting::add, Runnable::run);
        Path file = Files.write(folder.resolve("large.pes"),
                new PesCodec().write(manyStitches(25_000), new WriteOptions("large")));
        large.open(file);
        waiting.remove().run();
        PrintViewModel dialog =
                new PrintViewModel(large, machines, Designs.MEASURE, Runnable::run, Runnable::run, PaperSize.A4);
        dialog.start();
        Finding merge = new Finding(Severity.WARNING, "SHORT_STITCH", "Short",
                Optional.of(Fix.of(new Correction.MergeShortStitches())));

        for (int round = 0; round < 2; round++) {
            assertThat(dialog.canPrintProperty().get()).isTrue();

            large.applyFix(merge, large.planProperty().get());

            assertThat(dialog.canPrintProperty().get()).isFalse();
            assertThat(dialog.templateProperty().get()).isNull();
            assertThat(dialog.messageProperty().get()).isEqualTo("Working out the design…");
            dialog.paperProperty().set(round == 0 ? PaperSize.LETTER : PaperSize.A4);
            assertThat(dialog.messageProperty().get()).isEqualTo("Working out the design…");
            dialog.print(printer);
            assertThat(printer.askedFor).isEmpty();

            waiting.remove().run();
        }
        assertThat(dialog.canPrintProperty().get()).isTrue();

        // Taken back before its plan was there, so the plan on screen is the one of the design again.
        large.undoFix();
        large.undoFix();
        waiting.remove().run();
        waiting.clear();
        large.applyFix(merge, large.planProperty().get());
        large.undoFix();

        assertThat(dialog.canPrintProperty().get()).isTrue();
        assertThat(dialog.messageProperty().get()).doesNotContain("Working out");
    }

    private static StitchPlan manyStitches(int count) {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            commands.add(new Command.Stitch(new Point(i % 100 * 0.4 - 20, i / 100 % 100 * 0.4 - 20)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "", "", ""), commands)));
    }

    @Test
    void printsThePlanOnThePaperThatWasPicked() {
        model.print(printer);

        assertThat(printer.askedFor).containsExactly(PaperSize.A4);
        assertThat(printer.printed).hasSize(1);
        assertThat(printer.design).isSameAs(model.templateProperty().get().picture());
        assertThat(model.messageProperty().get()).contains("Measure both rulers");
        assertThat(model.busyProperty().get()).isFalse();
    }

    @Test
    void printsNothingWhenTheDialogIsCancelled() {
        printer.cancelled = true;

        model.print(printer);

        assertThat(printer.printed).isNull();
        assertThat(model.messageProperty().get()).isEqualTo("Nothing was printed.");
    }

    @Test
    void printsNothingOnAPageThatIsTooSmallAndSaysBothSizes() {
        printer.page = new PageSize(150, 200);

        model.print(printer);

        assertThat(printer.printed).isNull();
        assertThat(printer.cancelledJobs).isEqualTo(1);
        assertThat(model.messageProperty().get()).startsWith("This page is too small.")
                .contains("but only 52.9 × 70.6 mm").endsWith("Nothing was printed.");
    }

    @Test
    void neverPrintsWithoutTheDialogOfTheSystem() {
        printer.canAsk = false;

        model.print(printer);

        assertThat(printer.askedFor).isEmpty();
        assertThat(model.messageProperty().get()).contains("nothing was printed");
    }

    @Test
    void saysWhenThereIsNoPrinter() {
        printer.problem = "There is no printer set up on this computer.";

        model.print(printer);

        assertThat(model.messageProperty().get()).isEqualTo(printer.problem);
    }

    @Test
    void showsTheChangedThreads() {
        int before = model.templateProperty().get().picture().getRGB(2, 40);

        designs.recolorBlock(1, new ThreadColor(0xCC0000, "Red", "Mine", "7"));

        assertThat(model.templateProperty().get().picture().getRGB(2, 40)).isNotEqualTo(before);
        assertThat(model.templateProperty().get().pages().getFirst().items())
                .anyMatch(item -> item instanceof PageItem.Text text && text.text().equals("2. Red, Mine 7"));
    }

    @Test
    void stopsFollowingTheDesignWhenTheDialogCloses() {
        PrintViewModel.Template shown = model.templateProperty().get();
        model.stop();

        designs.recolorBlock(0, new ThreadColor(0xCC0000, "Red", "Mine", "7"));

        assertThat(model.templateProperty().get()).isSameAs(shown);
    }

    @Test
    void drawsPaleColorsWhenAsked() {
        BufferedImage full = model.templateProperty().get().picture();

        model.paleProperty().set(true);

        assertThat(model.templateProperty().get().picture()).isNotSameAs(full);
    }

    @Test
    void showsAnotherPageFirstWhenThePickedPaperDoesntHoldTheField() {
        PrintViewModel.Template before = model.templateProperty().get();
        printer.page = new PageSize(264, 640);

        model.print(printer);

        assertThat(printer.printed).isNull();
        assertThat(printer.cancelledJobs).isEqualTo(1);
        assertThat(model.messageProperty().get()).contains("Nothing was printed").contains("left out");
        assertThat(model.templateProperty().get()).isNotSameAs(before);
        assertThat(dashed(model.templateProperty().get().pages())).isFalse();

        model.print(printer);

        assertThat(printer.printed).isNotNull();
        assertThat(dashed(printer.printed)).isFalse();
    }

    @Test
    void saysThatAllPagesArePrintedWhenThereIsMoreThanOne() throws Exception {
        designs.open(Files.write(folder.resolve("many.pes"),
                new PesCodec().write(Designs.rectangle(-20, -20, 20, 20, 60), new WriteOptions("many"))));
        printer.page = new PageSize(520, 700);

        model.print(printer);

        assertThat(printer.printed).hasSizeGreaterThan(1);
        assertThat(model.messageProperty().get()).contains("All " + printer.printed.size() + " pages");
    }

    @Test
    void printsAtOnceWhenOnlyTheMarginsDiffer() {
        printer.page = new PageSize(520, 760);

        model.print(printer);

        assertThat(printer.printed).isNotNull();
    }

    @Test
    void keepsSayingThatTheDesignCouldntBeDrawn() {
        PrintViewModel failing = new PrintViewModel(designs, machines, Designs.MEASURE, Runnable::run,
                Runnable::run, PaperSize.A4, (plan, pale) -> {
                    throw new IllegalStateException("No picture");
                });
        failing.start();

        failing.paperProperty().set(PaperSize.LETTER);

        assertThat(failing.messageProperty().get()).contains("couldn't draw");
        assertThat(failing.canPrintProperty().get()).isFalse();
    }

    private static boolean dashed(List<TemplateLayout.Page> pages) {
        return pages.getFirst().items().stream()
                .anyMatch(item -> item instanceof PageItem.Line line && line.dashed());
    }

    /** Stands for the printers of the computer, which no test touches. */
    private static final class FakePrinter implements PrintDevice {
        private boolean canAsk = true;
        private boolean cancelled;
        private String problem;
        private PageSize page = new PageSize(571, 817);
        private final List<PaperSize> askedFor = new ArrayList<>();
        private List<TemplateLayout.Page> printed;
        private BufferedImage design;
        private int cancelledJobs;

        @Override
        public boolean canAsk() {
            return canAsk;
        }

        @Override
        public Optional<Job> ask(PaperSize paper) {
            askedFor.add(paper);
            if (problem != null) {
                throw new PrintProblemException(problem);
            }
            return cancelled ? Optional.empty() : Optional.of(new Job() {
                @Override
                public PageSize page() {
                    return page;
                }

                @Override
                public boolean print(List<TemplateLayout.Page> pages, BufferedImage picture) {
                    printed = pages;
                    design = picture;
                    return true;
                }

                @Override
                public void cancel() {
                    cancelledJobs++;
                }
            });
        }
    }
}
