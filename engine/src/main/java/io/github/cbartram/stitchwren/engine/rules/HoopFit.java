// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Whether a plan stays inside the sewing field, and how to bring it there. The frame moves during a jump too, so jumps
 * count as much as stitches.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class HoopFit {
    /** An area in units of 0.1 mm. */
    public record Area(long minX, long minY, long maxX, long maxY) {
        public long width() {
            return maxX - minX;
        }

        public long height() {
            return maxY - minY;
        }

        private boolean insideField(double widthMm, double heightMm) {
            return 2 * Math.max(-minX, maxX) <= Grid.units(widthMm)
                    && 2 * Math.max(-minY, maxY) <= Grid.units(heightMm);
        }
    }

    /**
     * A plan that was brought into the field.
     *
     * @param scale 1 when the design only moved
     */
    public record Fitted(StitchPlan plan, double scale) {
    }

    /** The area that gets sewn. A plan without stitches has none. */
    public static Optional<Area> sewn(StitchPlan plan) {
        return area(plan, false);
    }

    /**
     * The area that gets sewn in millimeters, as a machine file holds it, on steps of 0.1 mm. It is the size that is
     * shown. {@link StitchPlan#bounds()} can lie up to half a step beside it on each side.
     */
    public static Optional<Bounds> written(StitchPlan plan) {
        return sewn(plan).map(area -> new Bounds(area.minX() / 10.0, area.minY() / 10.0, area.maxX() / 10.0,
                area.maxY() / 10.0));
    }

    /** Whether every stitch and jump is inside the field. */
    public static boolean inside(StitchPlan plan, MachineProfile machine) {
        return inside(plan, machine.fieldWidthMm(), machine.fieldHeightMm());
    }

    /**
     * Centers the design, or else shrinks it by a little and centers it. The stitches set the center when that brings
     * the jumps inside too, and the stitches and jumps together otherwise. Empty when neither is enough.
     */
    public static Optional<Fitted> fit(StitchPlan plan, MachineProfile machine) {
        return fit(plan, machine.fieldWidthMm(), machine.fieldHeightMm());
    }

    /** The same for a sewing field of this size. */
    public static Optional<Fitted> fit(StitchPlan plan, double widthMm, double heightMm) {
        Optional<Area> sewn = sewn(plan);
        if (sewn.isEmpty()) {
            return Optional.empty();
        }
        List<Area> references = List.of(sewn.get(), area(plan, true).orElseThrow());
        long fieldWidth = Grid.units(widthMm);
        long fieldHeight = Grid.units(heightMm);
        for (Area reference : references) {
            if (reference.width() <= fieldWidth && reference.height() <= fieldHeight) {
                StitchPlan moved = transform(plan, reference, 1);
                if (inside(moved, widthMm, heightMm)) {
                    return Optional.of(new Fitted(moved, 1));
                }
            }
        }
        for (Area reference : references) {
            double scale = Math.min((double) fieldWidth / reference.width(),
                    (double) fieldHeight / reference.height());
            if (scale < 1 && scale >= StartingValues.SMALLEST_SHRINK_SCALE) {
                StitchPlan shrunk = transform(plan, reference, scale);
                if (inside(shrunk, widthMm, heightMm)) {
                    return Optional.of(new Fitted(shrunk, scale));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean inside(StitchPlan plan, double widthMm, double heightMm) {
        return area(plan, true).map(area -> area.insideField(widthMm, heightMm)).orElse(true);
    }

    private static Optional<Area> area(StitchPlan plan, boolean withJumps) {
        long minX = Long.MAX_VALUE;
        long minY = Long.MAX_VALUE;
        long maxX = Long.MIN_VALUE;
        long maxY = Long.MIN_VALUE;
        for (StitchBlock block : plan.blocks()) {
            for (Command command : block.commands()) {
                Point to = switch (command) {
                    case Command.Stitch(Point at) -> at;
                    case Command.Jump(Point at) -> withJumps ? at : null;
                    case Command.Trim _ -> null;
                };
                if (to != null) {
                    minX = Math.min(minX, Grid.units(to.x()));
                    minY = Math.min(minY, Grid.units(to.y()));
                    maxX = Math.max(maxX, Grid.units(to.x()));
                    maxY = Math.max(maxY, Grid.units(to.y()));
                }
            }
        }
        return minX > maxX ? Optional.empty() : Optional.of(new Area(minX, minY, maxX, maxY));
    }

    /**
     * Moves the middle of the reference area to the hoop center and scales around it. When the plan starts with a
     * stitch that would now be a long way from the center, a jump goes in front of it.
     */
    private static StitchPlan transform(StitchPlan plan, Area reference, double scale) {
        double centerX = (reference.minX() + reference.maxX()) / 2.0;
        double centerY = (reference.minY() + reference.maxY()) / 2.0;
        List<StitchBlock> blocks = new ArrayList<>(plan.blocks().size());
        boolean moved = false;
        for (StitchBlock block : plan.blocks()) {
            List<Command> commands = new ArrayList<>(block.commands().size());
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        Point at = place(to, centerX, centerY, scale);
                        if (!moved && LongStitches.isLong(Point.ORIGIN, at)) {
                            commands.add(new Command.Jump(at));
                        }
                        commands.add(new Command.Stitch(at));
                        moved = true;
                    }
                    case Command.Jump(Point to) -> {
                        commands.add(new Command.Jump(place(to, centerX, centerY, scale)));
                        moved = true;
                    }
                    case Command.Trim trim -> commands.add(trim);
                }
            }
            blocks.add(block.withCommands(commands));
        }
        return new StitchPlan(blocks);
    }

    private static Point place(Point point, double centerX, double centerY, double scale) {
        return new Point(Math.round((Grid.units(point.x()) - centerX) * scale) / 10.0,
                Math.round((Grid.units(point.y()) - centerY) * scale) / 10.0);
    }
}
