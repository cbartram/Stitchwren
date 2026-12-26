// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import java.util.Arrays;
import java.util.Locale;

/**
 * Collects the time between frames.
 */
public final class FrameTimes {
    /** One frame at 60 frames per second, with a little room for uneven timing. */
    private static final double LATE_MILLIS = 1000 / 60.0 + 1;

    private double[] millis = new double[1024];
    private int size;

    public void add(double value) {
        if (size == millis.length) {
            millis = Arrays.copyOf(millis, 2 * size);
        }
        millis[size++] = value;
    }

    public void clear() {
        size = 0;
    }

    public Summary summary() {
        if (size == 0) {
            return new Summary(0, 0, 0, 0, 0, 0);
        }
        double[] sorted = Arrays.copyOf(millis, size);
        Arrays.sort(sorted);
        double sum = Arrays.stream(sorted).sum();
        return new Summary(size, 1000 * size / sum, sorted[size / 2], sorted[(int) (size * 0.95)], sorted[size - 1],
                100.0 * Arrays.stream(sorted).filter(value -> value > LATE_MILLIS).count() / size);
    }

    /**
     * @param perSecond frames per second on average
     * @param slow      95 of 100 frames took at most this many milliseconds
     */
    public record Summary(int frames, double perSecond, double median, double slow, double worst,
                          double latePercent) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT,
                    "%4.0f fps, median %6.2f ms, 95%% under %6.2f ms, worst %6.2f ms, %4.1f%% late",
                    perSecond, median, slow, worst, latePercent);
        }
    }
}
