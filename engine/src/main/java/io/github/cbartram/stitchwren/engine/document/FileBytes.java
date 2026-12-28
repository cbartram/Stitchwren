// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * The content of a file. It never changes, so that everything that holds it can share it. Two are equal when they hold
 * the same bytes.
 */
public final class FileBytes {
    private final byte[] bytes;
    private final int hash;

    private FileBytes(byte[] bytes) {
        this.bytes = bytes;
        this.hash = Arrays.hashCode(bytes);
    }

    /** A copy of these bytes. */
    public static FileBytes of(byte[] bytes) {
        return new FileBytes(bytes.clone());
    }

    /** The content, to read. Nothing is copied. */
    public ByteBuffer read() {
        return ByteBuffer.wrap(bytes).asReadOnlyBuffer();
    }

    public int size() {
        return bytes.length;
    }

    @Override
    public boolean equals(Object other) {
        return other == this || other instanceof FileBytes file && hash == file.hash
                && Arrays.equals(bytes, file.bytes);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return bytes.length + " bytes";
    }
}
