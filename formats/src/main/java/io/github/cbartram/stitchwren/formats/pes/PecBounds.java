// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.Units;

/**
 * The bounds of the stitches in units of 0.1 mm, taken from rounded positions so they match the stitch data.
 */
record PecBounds(int minX, int minY, int maxX, int maxY) {
    static PecBounds of(Bounds bounds) throws DesignEncodingException {
        return new PecBounds(Units.fromMm(bounds.minX()), Units.fromMm(bounds.minY()),
                Units.fromMm(bounds.maxX()), Units.fromMm(bounds.maxY()));
    }

    int width() {
        return maxX - minX;
    }

    int height() {
        return maxY - minY;
    }
}
