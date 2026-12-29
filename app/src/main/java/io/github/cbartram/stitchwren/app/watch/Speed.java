// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

/** How fast a design plays. */
public enum Speed {
    SINGLE("Single stitches", 4),
    SLOW("Slow", 60),
    FAST("Fast", 600),
    VERY_FAST("Very fast", 4000);

    /** Very fast, a design never takes longer than this many seconds. */
    private static final double LONGEST = 30;

    private final String title;
    private final double rate;

    Speed(String title, double rate) {
        this.title = title;
        this.rate = rate;
    }

    public String title() {
        return title;
    }

    /** Stitches in a second, for a design with so many. */
    double rate(int stitches) {
        return this == VERY_FAST ? Math.max(rate, stitches / LONGEST) : rate;
    }
}
