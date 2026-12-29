// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.timeline;

import java.util.Arrays;

/**
 * Where the parts of a design lie on a bar, in sewing order, and which part and stitch is at a place of it. A part is
 * as wide as its share of the stitches, but not narrower than a smallest width. When there isn't room for that many
 * smallest widths, all parts that are short of it share equally, so the bar never gets wider than it is.
 *
 * <p>Places are distances from the left end of the bar. Parts and stitches are counted from 0.
 */
public final class TimelineLayout {
    private final int[] counts;
    /** The stitches before each part, and all of them at the end. */
    private final int[] before;
    /** Where each part starts, and the width of the bar at the end. */
    private final double[] edges;

    private TimelineLayout(int[] counts, int[] before, double[] edges) {
        this.counts = counts;
        this.before = before;
        this.edges = edges;
    }

    /**
     * @param stitches how many stitches each part has
     * @param width    of the bar
     * @param smallest how narrow a part may be while there is room
     */
    public static TimelineLayout of(int[] stitches, double width, double smallest) {
        int[] counts = stitches.clone();
        int parts = counts.length;
        int[] before = new int[parts + 1];
        for (int i = 0; i < parts; i++) {
            before[i + 1] = before[i] + counts[i];
        }
        double all = Math.max(0, width);
        double[] widths = widths(counts, all, parts == 0 ? 0 : Math.min(smallest, all / parts));
        double[] edges = new double[parts + 1];
        for (int i = 0; i < parts; i++) {
            edges[i + 1] = edges[i] + widths[i];
        }
        if (parts > 0) {
            edges[parts] = all;
        }
        return new TimelineLayout(counts, before, edges);
    }

    private static double[] widths(int[] counts, double width, double smallest) {
        int parts = counts.length;
        boolean[] small = new boolean[parts];
        double[] widths = new double[parts];
        boolean changed = true;
        double rest = width;
        double sum = 0;
        while (changed) {
            changed = false;
            rest = width;
            sum = 0;
            for (int i = 0; i < parts; i++) {
                if (small[i]) {
                    rest -= smallest;
                } else {
                    sum += counts[i];
                }
            }
            for (int i = 0; i < parts; i++) {
                if (!small[i] && (sum == 0 || rest * counts[i] / sum < smallest)) {
                    small[i] = true;
                    changed = true;
                }
            }
        }
        boolean allSmall = true;
        for (int i = 0; i < parts; i++) {
            allSmall &= small[i];
        }
        if (allSmall) {
            Arrays.fill(widths, parts == 0 ? 0 : width / parts);
            return widths;
        }
        for (int i = 0; i < parts; i++) {
            widths[i] = small[i] ? smallest : rest * counts[i] / sum;
        }
        return widths;
    }

    /**
     * The same places, moved to whole pixels of a screen with this scale. Drawing from them and picking from them then
     * agrees everywhere. A part that is narrower than a pixel may be left without one.
     */
    public TimelineLayout snapped(double scale) {
        double[] whole = new double[edges.length];
        for (int i = 0; i < edges.length; i++) {
            whole[i] = Math.round(edges[i] * scale) / scale;
        }
        return new TimelineLayout(counts, before, whole);
    }

    public int parts() {
        return counts.length;
    }

    public double start(int part) {
        return edges[part];
    }

    public double end(int part) {
        return edges[part + 1];
    }

    /** The part at a place, the first or last one for a place beyond the bar, and -1 without parts. */
    public int partAt(double place) {
        if (counts.length == 0) {
            return -1;
        }
        // The last part that starts at or before the place. Parts without any room share their start with it.
        int low = 0;
        int high = counts.length - 1;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (edges[middle] <= place) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        while (low > 0 && edges[low] >= edges[counts.length]) {
            low--;
        }
        return low;
    }

    /** The stitches of all parts. */
    public int stitches() {
        return before[counts.length];
    }

    /** The stitch of the design at a place, and -1 when there are no stitches. */
    public int stitchAt(double place) {
        if (stitches() == 0) {
            return -1;
        }
        int part = partAt(place);
        double width = end(part) - start(part);
        double share = width > 0 ? (place - start(part)) / width : 0;
        int within = Math.clamp((int) Math.floor(share * counts[part]), 0, Math.max(0, counts[part] - 1));
        return Math.min(before[part] + within, stitches() - 1);
    }

    /**
     * How many stitches are sewn when the handle stands at a place: none at the left end, all of them at the right one,
     * and in between up to the stitch that has its room there. So the part of that stitch is the part below the handle,
     * wherever a part has any room.
     */
    public int positionAt(double place) {
        if (stitches() == 0 || place <= 0) {
            return 0;
        }
        return place >= edges[counts.length] ? stitches() : stitchAt(place) + 1;
    }

    /** Where the handle stands when so many stitches are sewn: in the middle of the room of the last one. */
    public double placeOfPosition(int position) {
        if (stitches() == 0 || position <= 0) {
            return 0;
        }
        return position >= stitches() ? edges[counts.length] : placeOf(position - 1);
    }

    /** The middle of the room that a stitch has on the bar. */
    public double placeOf(int stitch) {
        int index = Math.clamp(stitch, 0, Math.max(0, stitches() - 1));
        for (int part = 0; part < counts.length; part++) {
            if (index < before[part + 1]) {
                return start(part) + (index - before[part] + 0.5) / counts[part] * (end(part) - start(part));
            }
        }
        return 0;
    }
}
