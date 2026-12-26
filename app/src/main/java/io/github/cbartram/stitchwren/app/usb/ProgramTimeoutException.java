// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;

/** A program didn't end in time and was stopped. */
final class ProgramTimeoutException extends IOException {
    ProgramTimeoutException(String program) {
        super(program + " didn't answer in time");
    }
}
