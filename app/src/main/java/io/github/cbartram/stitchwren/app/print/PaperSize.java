// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import java.util.Locale;
import java.util.Set;

/**
 * The papers that the print dialog of the app offers, upright and in points.
 */
public enum PaperSize {
    LETTER("Letter", 8.5 * 72, 11 * 72),
    A4("A4", 210 * PageSize.POINTS_PER_MM, 297 * PageSize.POINTS_PER_MM);

    /**
     * The margin that the preview counts with, half an inch. The margins of the printer are only known after it is
     * picked, and the page is then laid out again with them.
     */
    static final double PREVIEW_MARGIN = 36;

    private final String title;
    private final double width;
    private final double height;

    PaperSize(String title, double width, double height) {
        this.title = title;
        this.width = width;
        this.height = height;
    }

    public String title() {
        return title;
    }

    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

    /** What the preview takes for the printable part of this paper. */
    public PageSize previewPage() {
        return new PageSize(width - 2 * PREVIEW_MARGIN, height - 2 * PREVIEW_MARGIN);
    }

    /** Letter where it is the usual paper, and A4 everywhere else. */
    public static PaperSize usualFor(Locale locale) {
        return Set.of("US", "CA", "MX", "PH", "CL", "CO").contains(locale.getCountry()) ? LETTER : A4;
    }
}
