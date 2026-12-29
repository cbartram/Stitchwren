// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Which design a click means. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Picking {
    /** Half the width of a thread as it is drawn. */
    private static final double THREAD_HALF_MM = 0.2;

    /**
     * The designs under a point, the one that a click takes first. Those with a stitch near the point come before
     * those that only surround it, and of each the one that is sewn last comes first.
     *
     * @param items       the designs in sewing order
     * @param document    that holds their stitches
     * @param toleranceMm how far beside still counts, which depends on the zoom
     */
    public static List<ObjectId> under(List<Outlines.Item> items, Document document, Point point, double toleranceMm) {
        List<ObjectId> stitched = new ArrayList<>();
        List<ObjectId> around = new ArrayList<>();
        for (Outlines.Item item : items.reversed()) {
            if (!item.placed().outline().contains(item.placed().transform(), point, toleranceMm)) {
                continue;
            }
            boolean near = document.object(item.id())
                    .map(object -> switch (object) {
                        case ImportedDesign design -> near(design.source(), item, point, toleranceMm);
                    })
                    .orElse(false);
            (near ? stitched : around).add(item.id());
        }
        stitched.addAll(around);
        return stitched;
    }

    /**
     * What is picked after a click.
     *
     * @param under     the designs under the pointer, as {@link #under} gives them
     * @param picked    the designs that were picked
     * @param toggle    whether Shift or Ctrl (Command on a Mac) is held, which adds and takes away
     * @param samePlace whether the click before this one was at this place, which then goes on to the next design below
     */
    public static Set<ObjectId> click(List<ObjectId> under, Set<ObjectId> picked, boolean toggle, boolean samePlace) {
        if (toggle) {
            Set<ObjectId> next = new LinkedHashSet<>(picked);
            if (!under.isEmpty() && !next.remove(under.getFirst())) {
                next.add(under.getFirst());
            }
            return next;
        }
        if (under.isEmpty()) {
            return Set.of();
        }
        int at = samePlace && picked.size() == 1 ? under.indexOf(picked.iterator().next()) : -1;
        return Set.of(under.get((at + 1) % under.size()));
    }

    /** Whether a thread of the design passes near a point, found by taking the point back to the design as read. */
    private static boolean near(StitchPlan source, Outlines.Item item, Point point, double toleranceMm) {
        Transform transform = item.placed().transform();
        Point middle = Outlines.middle(item.placed().outline());
        double dx = point.x() - middle.x() - Math.rint(transform.x() * 10) / 10;
        double dy = point.y() - middle.y() - Math.rint(transform.y() * 10) / 10;
        double cos = Math.cos(Math.toRadians(transform.degrees()));
        double sin = Math.sin(Math.toRadians(transform.degrees()));
        double x = (cos * dx + sin * dy) / transform.scale();
        double y = (-sin * dx + cos * dy) / transform.scale();
        Point as = new Point(middle.x() + (transform.mirrored() ? -x : x), middle.y() + y);
        double reach = Math.max(THREAD_HALF_MM, toleranceMm / transform.scale());
        for (StitchBlock block : source.blocks()) {
            Point from = null;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (distance(as, from == null ? to : from, to) <= reach) {
                            return true;
                        }
                        from = to;
                    }
                    case Command.Jump(Point to) -> from = to;
                    case Command.Trim _ -> {
                    }
                }
            }
        }
        return false;
    }

    private static double distance(Point point, Point from, Point to) {
        double x = to.x() - from.x();
        double y = to.y() - from.y();
        double length = x * x + y * y;
        double along = length == 0 ? 0
                : Math.clamp(((point.x() - from.x()) * x + (point.y() - from.y()) * y) / length, 0, 1);
        return Math.hypot(point.x() - from.x() - along * x, point.y() - from.y() - along * y);
    }
}
