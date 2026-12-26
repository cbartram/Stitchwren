// SPDX-License-Identifier: GPL-3.0-only
// Ported from DstReader.py and DstWriter.py in pyembroidery (MIT). See NOTICE.md.
package io.github.cbartram.stitchwren.formats.dst;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The three byte records of a DST file. A move is a sum of signed powers of three, one bit each, and Y points up.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class DstRecord {
    /** The largest move per axis: 81 + 27 + 9 + 3 + 1. */
    static final int MAX_MOVE = 121;
    static final int STITCH = 0x03;
    static final int JUMP = 0x83;
    static final int COLOR_CHANGE = 0xC3;
    static final int SEQUIN_MODE = 0x43;
    static final int END = 0xF3;

    private static final int[] WEIGHTS = {81, 27, 9, 3, 1};
    /** Bit positions in the record as a 24 bit number, first byte highest, in the order of the weights. */
    private static final int[] X_PLUS = {2, 10, 18, 8, 16};
    private static final int[] X_MINUS = {3, 11, 19, 9, 17};
    private static final int[] Y_PLUS = {5, 13, 21, 15, 23};
    private static final int[] Y_MINUS = {4, 12, 20, 14, 22};

    /** @param dy the move with Y pointing down, as everywhere outside this class */
    static int encode(int dx, int dy, int kind) {
        return kind | axis(dx, X_PLUS, X_MINUS) | axis(-dy, Y_PLUS, Y_MINUS);
    }

    static int dx(int record) {
        return value(record, X_PLUS, X_MINUS);
    }

    static int dy(int record) {
        return -value(record, Y_PLUS, Y_MINUS);
    }

    static int kind(int record) {
        if ((record & END) == END) {
            return END;
        }
        int kind = record & COLOR_CHANGE;
        return kind == COLOR_CHANGE || kind == SEQUIN_MODE || kind == JUMP ? kind : STITCH;
    }

    private static int axis(int value, int[] plus, int[] minus) {
        if (Math.abs(value) > MAX_MOVE) {
            throw new IllegalArgumentException("A DST record can't hold a move of " + value);
        }
        int bits = 0;
        int rest = value;
        for (int i = 0; i < WEIGHTS.length; i++) {
            int reachOfSmallerWeights = WEIGHTS[i] / 2;
            if (rest > reachOfSmallerWeights) {
                bits |= 1 << plus[i];
                rest -= WEIGHTS[i];
            } else if (rest < -reachOfSmallerWeights) {
                bits |= 1 << minus[i];
                rest += WEIGHTS[i];
            }
        }
        return bits;
    }

    private static int value(int record, int[] plus, int[] minus) {
        int value = 0;
        for (int i = 0; i < WEIGHTS.length; i++) {
            value += WEIGHTS[i] * ((record >> plus[i] & 1) - (record >> minus[i] & 1));
        }
        return value;
    }
}
