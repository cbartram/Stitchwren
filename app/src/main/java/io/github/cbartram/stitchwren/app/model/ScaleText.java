// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.engine.arrange.Density;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** The words about what scaling does to the stitches of a design. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ScaleText {
    /**
     * How much a scale matters, judged by the percent that is shown, so that the same words never come with and without
     * a warning.
     */
    public static Density.Level level(double scale) {
        return Density.at(Math.round(scale * 100) / 100.0).level();
    }

    /**
     * For example "scaled to 92 %. Stitches lie 8 % closer together.", with more from the first warning level on.
     * Empty when the size reads as 100 %.
     */
    public static String of(double scale) {
        long percent = Math.round(scale * 100);
        if (percent == 100) {
            return "";
        }
        boolean closer = percent < 100;
        String words = "scaled to " + percent + " %. Stitches lie " + Math.abs(percent - 100) + " % "
                + (closer ? "closer together." : "further apart.");
        return words + switch (level(scale)) {
            case FINE -> "";
            case WARNING -> " Sew a test on scrap fabric first.";
            case STRONG_WARNING -> closer ? " Sewing can easily fail like this."
                    : " Gaps between the rows are likely.";
        };
    }
}
