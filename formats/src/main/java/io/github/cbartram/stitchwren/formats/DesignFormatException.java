// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

/**
 * A file that can't be read. The message is meant for a person, and the offset helps with debugging.
 */
public class DesignFormatException extends Exception {
    private final long offset;

    public DesignFormatException(String message, long offset) {
        super(message);
        this.offset = offset;
    }

    /** The position in the file where reading failed. */
    public long offset() {
        return offset;
    }
}
