// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Point;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The steps of 0.1 mm that machine files hold. Rules measure between rounded positions, as the machine sees them.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Grid {
    static long units(double mm) {
        return Math.round(mm * 10);
    }

    /** Whether two positions are the same place in a file. */
    static boolean same(Point one, Point other) {
        return units(one.x()) == units(other.x()) && units(one.y()) == units(other.y());
    }

    static double length(Point from, Point to) {
        return Math.hypot(units(to.x()) - units(from.x()), units(to.y()) - units(from.y()));
    }
}
