// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;

/**
 * The sewing field, with its middle at the middle of the hoop.
 */
public record Field(double widthMm, double heightMm) {
    public Field {
        if (!(widthMm > 0 && heightMm > 0 && widthMm < Double.MAX_VALUE && heightMm < Double.MAX_VALUE)) {
            throw new IllegalArgumentException("Not a sewing field: " + widthMm + " x " + heightMm);
        }
    }

    public static Field of(MachineProfile machine) {
        return new Field(machine.fieldWidthMm(), machine.fieldHeightMm());
    }

    /** The farthest positions that a file may hold for this field, which are the edges that designs can touch. */
    public Bounds bounds() {
        return steps().toBounds();
    }

    Steps steps() {
        long x = Math.round(widthMm * 10) / 2;
        long y = Math.round(heightMm * 10) / 2;
        return new Steps(-x, -y, x, y);
    }
}
