// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;

/**
 * What talks to printers. The app has one for the system, and tests have a fake one.
 */
public interface PrintDevice {
    /** Whether the print dialog of the system can be shown. Without it, nothing must be printed. */
    boolean canAsk();

    /**
     * Shows the print dialog of the system, with this paper chosen.
     *
     * @return the job that the person asked for, or empty when they cancelled
     * @throws PrintProblemException when there is nothing to print with
     */
    Optional<Job> ask(PaperSize paper);

    /** A print job that the person agreed to. It ends with {@link #print} or {@link #cancel}. */
    interface Job {
        /** What the chosen printer can print on of the chosen paper. */
        PageSize page();

        /**
         * Sends the pages to the printer at a scale of one point to one point.
         *
         * @return whether the system took them
         */
        boolean print(List<TemplateLayout.Page> pages, BufferedImage design);

        void cancel();
    }
}
