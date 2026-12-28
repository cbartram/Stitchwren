// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

/**
 * Why nothing can be printed, in words for the person.
 */
public final class PrintProblemException extends RuntimeException {
    public PrintProblemException(String message) {
        super(message);
    }
}
