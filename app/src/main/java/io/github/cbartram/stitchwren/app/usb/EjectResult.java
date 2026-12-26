// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

/** How an eject ended. {@link #message()} is text for the person at the computer. */
public sealed interface EjectResult {
    String message();

    /** The drive can be pulled out. */
    record Done() implements EjectResult {
        @Override
        public String message() {
            return "You can pull out the drive now.";
        }
    }

    /** Something still has a file open on the drive, which stays mounted. */
    record StillInUse() implements EjectResult {
        @Override
        public String message() {
            return "The drive is still in use. Close the files and windows that use it, then try again.";
        }
    }

    /** The drive wasn't ejected, or nobody can tell whether it was. */
    record Failed(String message) implements EjectResult {
    }
}
