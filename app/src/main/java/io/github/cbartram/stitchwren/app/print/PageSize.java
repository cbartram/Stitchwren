// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

/**
 * The part of a page that can be printed on, in points. Positions on a page start at its top left corner.
 */
public record PageSize(double width, double height) {
    /** How many points a millimeter has. Everything in real size on a page is placed with this one number. */
    public static final double POINTS_PER_MM = 72 / 25.4;
}
