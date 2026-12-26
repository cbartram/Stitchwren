// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import java.util.Locale;

/**
 * How the messages of findings write lengths. A design is always checked in millimeters, whatever the text says.
 */
public interface LengthText {
    LengthText MILLIMETERS = new LengthText() {
        @Override
        public String stitch(double lengthMm) {
            return String.format(Locale.ROOT, "%.1f mm", lengthMm);
        }

        @Override
        public String size(double widthMm, double heightMm) {
            return String.format(Locale.ROOT, "%.1f x %.1f mm", widthMm, heightMm);
        }

        @Override
        public String field(double widthMm, double heightMm) {
            return String.format(Locale.ROOT, "%.0f x %.0f mm", widthMm, heightMm);
        }
    };

    /** The length of a stitch, which can be a fraction of a millimeter. */
    String stitch(double lengthMm);

    /** The width and height of a design. */
    String size(double widthMm, double heightMm);

    /** The width and height of a sewing field. */
    String field(double widthMm, double heightMm);
}
