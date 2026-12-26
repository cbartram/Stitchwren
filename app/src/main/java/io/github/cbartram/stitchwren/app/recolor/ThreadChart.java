// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.util.List;

/**
 * Threads that a person can choose from.
 *
 * @param name    what the chart is called on screen
 * @param threads each thread once
 */
public record ThreadChart(String name, List<ThreadColor> threads) {
    public ThreadChart {
        threads = threads.stream().distinct().toList();
    }

    /** The 64 threads that the machine knows by number. */
    public static ThreadChart brother() {
        return new ThreadChart("Brother (64 colors)", PecPalette.threads());
    }

    /** The list that the person imported. */
    public static ThreadChart own(List<ThreadColor> threads) {
        return new ThreadChart("My threads (" + threads.size() + ")", threads);
    }

    @Override
    public String toString() {
        return name;
    }
}
