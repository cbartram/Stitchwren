// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import java.util.Locale;

/**
 * How lengths are shown. Designs are always kept in millimeters.
 */
public enum LengthUnit {
    MILLIMETERS("Millimeters", "mm", 1, 1),
    INCHES("Inches", "in", 25.4, 2);

    private final String title;
    private final String symbol;
    private final double millimeters;
    private final int decimals;

    LengthUnit(String title, String symbol, double millimeters, int decimals) {
        this.title = title;
        this.symbol = symbol;
        this.millimeters = millimeters;
        this.decimals = decimals;
    }

    public String title() {
        return title;
    }

    /** For example "25.4 mm" or "1.00 in". */
    public String format(double lengthMm) {
        return number(lengthMm) + " " + symbol;
    }

    /** Width and height, for example "25.4 × 12.0 mm". */
    public String format(double widthMm, double heightMm) {
        return number(widthMm) + " × " + format(heightMm);
    }

    private String number(double lengthMm) {
        return String.format(Locale.ROOT, "%,." + decimals + "f", lengthMm / millimeters);
    }
}
