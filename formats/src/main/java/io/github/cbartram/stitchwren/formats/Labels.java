// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import java.text.Normalizer;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The 16 character design names inside machine files.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Labels {
    public static final int LENGTH = 16;

    /** Keeps what a machine can show, so "Émilie" becomes "Emilie", and pads it with spaces. */
    public static String encode(String name) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^ -~]", "_")
                .strip();
        return String.format("%-" + LENGTH + "s", plain.substring(0, Math.min(plain.length(), LENGTH)));
    }

    public static String decode(String label) {
        return label.split("[\\r\\n\\x00\\x1A]", 2)[0].strip();
    }
}
