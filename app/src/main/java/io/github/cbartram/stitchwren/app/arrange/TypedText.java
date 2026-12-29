// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.app.model.LengthUnit;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The text of a number field. A comma works like a point, and there is no grouping of thousands, so that no number can
 * be read in two ways. A unit that is typed counts, whatever the app is set to.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TypedText {
    private static final double MILLIMETERS_PER_INCH = 25.4;
    /** Inches as marks: a double quote, two single ones, and their curly and prime forms. */
    private static final String INCH_MARKS = "\"|''|\u2033|\u201C|\u201D|\u2032\u2032|\u2018\u2018|\u2019\u2019";
    private static final Pattern TYPED = Pattern.compile(
            "\\s*([+\\-\u2212]?)\\s*(\\d+(?:[.,]\\d*)?|[.,]\\d+)\\s*(mm|cm|in|\u00B0|" + INCH_MARKS + ")?\\s*",
            Pattern.CASE_INSENSITIVE);

    /** The length in millimeters, or nothing when the text isn't one. */
    public static OptionalDouble length(String text, LengthUnit unit) {
        Matcher typed = match(text);
        if (!typed.matches() || "\u00B0".equals(typed.group(3))) {
            return OptionalDouble.empty();
        }
        String mark = typed.group(3) == null ? null : typed.group(3).toLowerCase(Locale.ROOT);
        double millimeters = switch (mark) {
            case null -> unit == LengthUnit.INCHES ? MILLIMETERS_PER_INCH : 1;
            case "mm" -> 1;
            case "cm" -> 10;
            default -> MILLIMETERS_PER_INCH;
        };
        return OptionalDouble.of(number(typed) * millimeters);
    }

    /** The angle in degrees, or nothing when the text isn't one. */
    public static OptionalDouble angle(String text) {
        Matcher typed = match(text);
        if (!typed.matches() || typed.group(3) != null && !"\u00B0".equals(typed.group(3))) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(number(typed));
    }

    /** Spaces that don't break, as copied from a page, count as spaces. */
    private static Matcher match(String text) {
        return TYPED.matcher(text.replace('\u00A0', ' ').replace('\u202F', ' ').replace('\u2007', ' '));
    }

    /** For example "-14.0 mm" or "0.500 in". */
    public static String length(double mm, LengthUnit unit) {
        return unit == LengthUnit.INCHES ? fixed(mm / MILLIMETERS_PER_INCH, 3) + " in" : fixed(mm, 1) + " mm";
    }

    /** For example "90°" or "12.5°". */
    public static String degrees(double degrees) {
        String text = fixed(degrees, 1);
        return (text.endsWith(".0") ? text.substring(0, text.length() - 2) : text) + "\u00B0";
    }

    private static double number(Matcher typed) {
        double value = Double.parseDouble(typed.group(2).replace(',', '.'));
        return typed.group(1).isEmpty() || "+".equals(typed.group(1)) ? value : -value;
    }

    private static String fixed(double value, int decimals) {
        String text = String.format(Locale.ROOT, "%." + decimals + "f", value);
        return text.matches("-[0.]+") ? text.substring(1) : text;
    }
}
