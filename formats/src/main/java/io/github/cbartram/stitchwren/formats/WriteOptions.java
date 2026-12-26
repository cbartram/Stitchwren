// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import java.util.Objects;

/**
 * @param name the design name to store inside the file. Formats shorten it to what they can hold
 */
public record WriteOptions(String name) {
    public WriteOptions {
        Objects.requireNonNull(name, "name");
    }
}
