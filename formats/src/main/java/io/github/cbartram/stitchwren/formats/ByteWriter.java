// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Collects bytes, with integers in little endian order.
 */
public final class ByteWriter {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    public ByteWriter bytes(int... values) {
        for (int value : values) {
            out.write(value);
        }
        return this;
    }

    public ByteWriter bytes(byte[] values) {
        out.writeBytes(values);
        return this;
    }

    public ByteWriter fill(int value, int count) {
        for (int i = 0; i < count; i++) {
            out.write(value);
        }
        return this;
    }

    public ByteWriter u16(int value) {
        return bytes(value, value >> 8);
    }

    public ByteWriter u24(int value) {
        return bytes(value, value >> 8, value >> 16);
    }

    public ByteWriter u32(int value) {
        return bytes(value, value >> 8, value >> 16, value >> 24);
    }

    public ByteWriter f32(float value) {
        return u32(Float.floatToIntBits(value));
    }

    public ByteWriter ascii(String text) {
        return bytes(text.getBytes(StandardCharsets.US_ASCII));
    }

    public int size() {
        return out.size();
    }

    public byte[] toByteArray() {
        return out.toByteArray();
    }
}
