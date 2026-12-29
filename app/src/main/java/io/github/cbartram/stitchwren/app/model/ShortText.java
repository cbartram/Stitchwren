// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Long names and paths, shortened in the middle so that the start and the end can both be read. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ShortText {
    private static final String LEFT_OUT = "…";

    /** At most this many characters, with the middle left out when it takes that. */
    public static String middle(String text, int longest) {
        if (text.length() <= longest) {
            return text;
        }
        int start = (longest - 1) / 2;
        int end = text.length() - (longest - 1 - start);
        // Half of a character that takes two doesn't stay on its own.
        if (start > 0 && Character.isHighSurrogate(text.charAt(start - 1))) {
            start--;
        }
        if (Character.isLowSurrogate(text.charAt(end))) {
            end++;
        }
        return text.substring(0, start) + LEFT_OUT + text.substring(end);
    }
}
