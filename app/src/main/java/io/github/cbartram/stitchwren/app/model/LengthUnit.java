// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.engine.validate.LengthText;
import java.util.Locale;

/**
 * How lengths are shown. Designs are always kept in millimeters. Inches have three decimals, so that a short stitch
 * doesn't read as "0.01 in", and a design that is a little too wide doesn't read as wide as the field.
 */
public enum LengthUnit implements LengthText {
    MILLIMETERS("Millimeters", "mm", 1, 1),
    INCHES("Inches", "in", 25.4, 3);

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

    /** For example "25.4 mm" or "1.000 in". */
    public String format(double lengthMm) {
        return number(lengthMm) + " " + symbol;
    }

    /** Width and height, for example "25.4 × 12.0 mm". */
    public String format(double widthMm, double heightMm) {
        return number(widthMm) + " × " + format(heightMm);
    }

    @Override
    public String stitch(double lengthMm) {
        return format(lengthMm);
    }

    @Override
    public String size(double widthMm, double heightMm) {
        return format(widthMm, heightMm);
    }

    @Override
    public String field(double widthMm, double heightMm) {
        return format(widthMm, heightMm);
    }

    private String number(double lengthMm) {
        return String.format(Locale.ROOT, "%,." + decimals + "f", lengthMm / millimeters);
    }
}
