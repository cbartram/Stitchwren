// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

/**
 * How much of PES version 1 to write. The stitches are the same in both forms.
 */
public enum PesForm {
    /** Only the PEC section, which is what machines sew from. */
    SMALLEST,
    /** Also the design objects that desktop software reads. */
    FULL
}
