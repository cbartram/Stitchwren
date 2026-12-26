// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

/**
 * A plan that a file format has no room for. The message is meant for a person.
 */
public class DesignEncodingException extends Exception {
    public DesignEncodingException(String message) {
        super(message);
    }
}
