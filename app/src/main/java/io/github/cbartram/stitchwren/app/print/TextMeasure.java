// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

/**
 * How wide a line of text is on the page, in points. The window measures with the font that it prints with.
 */
@FunctionalInterface
public interface TextMeasure {
    double width(String text, double size, boolean bold);
}
