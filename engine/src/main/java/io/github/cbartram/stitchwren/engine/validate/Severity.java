// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

public enum Severity {
    /** The file must not be written. */
    ERROR,
    /** The design can be sewn, but the result may disappoint. */
    WARNING,
    /** Stitchwren has a replacement ready, and shows it. */
    FIXED
}
