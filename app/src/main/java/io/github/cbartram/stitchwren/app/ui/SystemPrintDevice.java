// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.print.PageSize;
import io.github.cbartram.stitchwren.app.print.PaperSize;
import io.github.cbartram.stitchwren.app.print.PrintDevice;
import io.github.cbartram.stitchwren.app.print.PrintProblemException;
import io.github.cbartram.stitchwren.app.print.TemplateLayout;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.PageRange;
import javafx.print.Paper;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.image.WritableImage;
import javafx.stage.Window;

/**
 * Printing with JavaFX. JavaFX never scales a node by itself: a unit of the node is a point on the paper, counted
 * from the top left corner of the printable area.
 *
 * <p>All four margins are the largest one of the printer ({@link Printer.MarginType#EQUAL}). JavaFX 25 puts the
 * corner of a sideways page where the opposite margins are, which makes no difference when they are equal.
 */
final class SystemPrintDevice implements PrintDevice {
    private final Supplier<Window> owner;

    SystemPrintDevice(Supplier<Window> owner) {
        this.owner = owner;
    }

    /**
     * Whether the print dialog of the system gets a window as its owner. Not on a Mac, where cancelling a dialog with
     * an owner beeps and takes the focus from the window (JDK-8293110).
     */
    static boolean ownsItsDialog(String system) {
        return !system.startsWith("Mac");
    }

    /** In headless mode JavaFX 25 says that the print dialog was accepted, without ever showing it. */
    @Override
    public boolean canAsk() {
        return !GraphicsEnvironment.isHeadless();
    }

    @Override
    public Optional<Job> ask(PaperSize paper) {
        if (!canAsk()) {
            return Optional.empty();
        }
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            throw new PrintProblemException("There is no printer set up on this computer.");
        }
        Paper wanted = paper == PaperSize.LETTER ? Paper.NA_LETTER : Paper.A4;
        job.getJobSettings().setJobName("Stitchwren template");
        job.getJobSettings().setPageLayout(layout(job.getPrinter(), wanted, PageOrientation.PORTRAIT));
        if (!job.showPrintDialog(ownsItsDialog(System.getProperty("os.name")) ? owner.get() : null)) {
            job.cancelJob();
            return Optional.empty();
        }
        PageLayout picked = job.getJobSettings().getPageLayout();
        return Optional.of(new SystemJob(job,
                layout(job.getPrinter(), picked.getPaper(), picked.getPageOrientation())));
    }

    private static PageLayout layout(Printer printer, Paper paper, PageOrientation orientation) {
        return printer.createPageLayout(paper, orientation, Printer.MarginType.EQUAL);
    }

    private record SystemJob(PrinterJob job, PageLayout layout) implements Job {
        @Override
        public PageSize page() {
            // JavaFX clips to whole points.
            return new PageSize(Math.floor(layout.getPrintableWidth()), Math.floor(layout.getPrintableHeight()));
        }

        @Override
        public boolean print(List<TemplateLayout.Page> pages, BufferedImage design) {
            job.getJobSettings().setPageLayout(layout);
            // JavaFX leaves a range of pages to the program and would print the first page in place of the second, so
            // every page is printed.
            job.getJobSettings().setPageRanges((PageRange[]) null);
            WritableImage picture = PageNodes.image(design);
            for (TemplateLayout.Page page : pages) {
                if (!job.printPage(layout, PageNodes.create(page, picture))) {
                    job.cancelJob();
                    return false;
                }
            }
            return job.endJob();
        }

        @Override
        public void cancel() {
            job.cancelJob();
        }
    }
}
