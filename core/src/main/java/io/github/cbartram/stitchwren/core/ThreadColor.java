// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import java.util.Objects;

/**
 * One physical thread. Two threads with the same color but another brand or code are different threads.
 *
 * @param rgb  the color as 0xRRGGBB
 * @param code the number printed on the spool, empty when unknown
 */
public record ThreadColor(int rgb, String name, String brand, String code) {
    public ThreadColor {
        if ((rgb & 0xFF000000) != 0) {
            throw new IllegalArgumentException("A thread color is 0xRRGGBB without alpha");
        }
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(brand, "brand");
        Objects.requireNonNull(code, "code");
    }

    public int red() {
        return rgb >> 16 & 0xFF;
    }

    public int green() {
        return rgb >> 8 & 0xFF;
    }

    public int blue() {
        return rgb & 0xFF;
    }

    public String hex() {
        return String.format("#%06X", rgb);
    }
}
