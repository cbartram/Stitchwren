// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Reads untrusted bytes. Every access outside the data ends in a {@link DesignFormatException}.
 */
public final class ByteReader {
    private final ByteBuffer data;
    private int position;

    public ByteReader(ByteBuffer data) {
        this.data = data.slice();
    }

    public int size() {
        return data.limit();
    }

    public int position() {
        return position;
    }

    public boolean hasRemaining(int count) {
        return count <= size() - position;
    }

    public void seek(long target) throws DesignFormatException {
        if (target < 0 || target > size()) {
            throw new DesignFormatException("The file is damaged or incomplete", position);
        }
        position = (int) target;
    }

    public int u8() throws DesignFormatException {
        if (position >= size()) {
            throw new DesignFormatException("The file ends too early, so the design is incomplete", position);
        }
        return data.get(position++) & 0xFF;
    }

    public int u24() throws DesignFormatException {
        return u8() | u8() << 8 | u8() << 16;
    }

    public long u32() throws DesignFormatException {
        return u24() | (long) u8() << 24;
    }

    public String latin1(int length) throws DesignFormatException {
        byte[] text = new byte[length];
        for (int i = 0; i < length; i++) {
            text[i] = (byte) u8();
        }
        return new String(text, StandardCharsets.ISO_8859_1);
    }
}
