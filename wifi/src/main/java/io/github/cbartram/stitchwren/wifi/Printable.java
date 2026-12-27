// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Makes text from a device safe to print and show: control characters, among them those that steer a terminal, and
 * invisible ones that turn the reading direction become question marks.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Printable {
    static String of(String text, int longest) {
        StringBuilder safe = new StringBuilder();
        text.codePoints().limit(longest).forEach(c -> safe.appendCodePoint(harmful(c) ? '?' : c));
        return safe.toString();
    }

    private static boolean harmful(int c) {
        return switch (Character.getType(c)) {
            case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
                    Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> true;
            default -> false;
        };
    }
}
