// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.io.IOException;

/**
 * An answer that is cut off, too large or not HTTP.
 */
final class DamagedAnswerException extends IOException {
    DamagedAnswerException(String message) {
        super(message);
    }
}
