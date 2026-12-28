// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

/**
 * Names an object of a document, so that a block can say where it came from. A document gives the numbers out,
 * counted from 1.
 */
public record ObjectId(int value) {
    /** For blocks that come from no object, such as those of a file, or from more than one. */
    public static final ObjectId NONE = new ObjectId(0);

    public ObjectId {
        if (value < 0) {
            throw new IllegalArgumentException("An object number can't be negative, got " + value);
        }
    }
}
