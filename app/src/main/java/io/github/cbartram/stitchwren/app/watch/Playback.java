// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import java.util.Arrays;

/**
 * Where playing is after some time. It counts the time that passed, so a slow computer leaves stitches out instead of
 * playing slower. At a thread change it can stop for a moment.
 */
final class Playback {
    /** How long playing stops at a thread change, in seconds. */
    static final double HOLD = 1.0;

    private final boolean forward;
    private int position;
    /** The part of a stitch that is done beyond the position. */
    private double fraction;
    private double hold;

    Playback(boolean forward, int from) {
        this.forward = forward;
        this.position = from;
    }

    boolean forward() {
        return forward;
    }

    int position() {
        return position;
    }

    /**
     * @param seconds since the last call
     * @param rate    stitches in a second
     * @param changes the positions of the thread changes in rising order, empty to not stop at them
     * @param all     the stitches of the design
     */
    int advance(double seconds, double rate, int[] changes, int all) {
        double time = seconds;
        int end = forward ? all : 0;
        while (position != end) {
            if (hold > 0) {
                double used = Math.min(hold, time);
                hold -= used;
                time -= used;
            }
            double steps = fraction + rate * time;
            if (steps < 1) {
                fraction = steps;
                break;
            }
            int stop = nextChange(changes, end);
            int distance = Math.abs(stop - position);
            if (steps < distance) {
                int whole = (int) steps;
                position += forward ? whole : -whole;
                fraction = steps - whole;
                break;
            }
            time = Math.max(0, time - (distance - fraction) / rate);
            position = stop;
            fraction = 0;
            if (stop != end) {
                hold = HOLD;
            }
        }
        return position;
    }

    private int nextChange(int[] changes, int end) {
        int found = Arrays.binarySearch(changes, position);
        int next = forward
                ? (found >= 0 ? found + 1 : -found - 1)
                : (found >= 0 ? found - 1 : -found - 2);
        return next >= 0 && next < changes.length ? changes[next] : end;
    }
}
