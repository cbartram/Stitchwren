// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.timeline;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * How well text reads on a color, by the contrast ratio of the accessibility guidelines for the web (WCAG).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Contrast {
    /** Whether black text reads better than white text on a color, given as 0xRRGGBB. */
    public static boolean blackReadsBetter(int rgb) {
        return ratio(rgb, 0x000000) >= ratio(rgb, 0xFFFFFF);
    }

    /** From 1, which can't be read, to 21 for black on white. */
    public static double ratio(int first, int second) {
        double one = luminance(first);
        double other = luminance(second);
        return (Math.max(one, other) + 0.05) / (Math.min(one, other) + 0.05);
    }

    private static double luminance(int rgb) {
        return 0.2126 * linear(rgb >> 16 & 0xFF) + 0.7152 * linear(rgb >> 8 & 0xFF) + 0.0722 * linear(rgb & 0xFF);
    }

    private static double linear(int value) {
        double share = value / 255.0;
        return share <= 0.04045 ? share / 12.92 : Math.pow((share + 0.055) / 1.055, 2.4);
    }
}
