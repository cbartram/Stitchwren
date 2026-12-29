// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Where a newly added design goes: beside the others, as near to the middle as it can be without touching the area of
 * any of them and without leaving the field. When there is no such place, it goes into the middle.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class FreePlace {
    public static Transform of(Placed added, List<Placed> others, Field field) {
        Transform middle = Align.center(List.of(added), field).getFirst();
        Placed centered = added.with(middle);
        Steps area = centered.reachSteps();
        Steps limit = field.steps();
        List<Steps> taken = others.stream().map(Placed::reachSteps).toList();
        long gap = Math.round(StartingValues.NEW_DESIGN_GAP_MM * 10);
        Set<Long> across = moves(Axis.X, area, taken, limit, gap);
        Set<Long> down = moves(Axis.Y, area, taken, limit, gap);
        long bestX = 0;
        long bestY = 0;
        double nearest = Double.POSITIVE_INFINITY;
        for (long x : across) {
            for (long y : down) {
                double away = Math.hypot(x, y);
                if (away < nearest && free(area, x, y, taken, limit, gap)) {
                    nearest = away;
                    bestX = x;
                    bestY = y;
                }
            }
        }
        return Limits.moved(middle, bestX, bestY);
    }

    /** The moves from the middle along one axis that are worth a try. */
    private static Set<Long> moves(Axis axis, Steps area, List<Steps> taken, Steps limit, long gap) {
        Set<Long> moves = new LinkedHashSet<>();
        moves.add(0L);
        moves.add(limit.min(axis) - area.min(axis));
        moves.add(limit.max(axis) - area.max(axis));
        for (Steps other : taken) {
            moves.add(other.max(axis) + gap - area.min(axis));
            moves.add(other.min(axis) - gap - area.max(axis));
        }
        return moves;
    }

    private static boolean free(Steps area, long x, long y, List<Steps> taken, Steps limit, long gap) {
        if (area.minX() + x < limit.minX() || area.maxX() + x > limit.maxX()
                || area.minY() + y < limit.minY() || area.maxY() + y > limit.maxY()) {
            return false;
        }
        return taken.stream().allMatch(other -> area.minX() + x >= other.maxX() + gap
                || area.maxX() + x <= other.minX() - gap
                || area.minY() + y >= other.maxY() + gap
                || area.maxY() + y <= other.minY() - gap);
    }
}
