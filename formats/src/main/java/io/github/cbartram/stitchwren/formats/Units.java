// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Converts between millimeters and the 0.1 mm integers that machine files use.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Units {
    /** Farther than any machine reaches, and small enough for the 16 bit fields in file headers. */
    private static final int LIMIT = 16_000;

    /**
     * Rounds an absolute position. Callers subtract rounded positions to get moves, because rounding the moves
     * themselves would let the errors add up.
     */
    public static int fromMm(double mm) throws DesignEncodingException {
        long units = Math.round(mm * 10);
        if (Math.abs(units) > LIMIT) {
            throw new DesignEncodingException("A stitch or jump is more than " + LIMIT / 10_000.0
                    + " m from the center, which can't be right");
        }
        return (int) units;
    }

    public static double toMm(long units) {
        return units / 10.0;
    }
}
