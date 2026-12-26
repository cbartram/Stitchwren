// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * A field of satin flowers, as dense as the largest designs a machine takes.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MeasureDesign {
    private static final int FLOWERS_PER_SIDE = 5;
    private static final int PETALS = 8;
    private static final double SPACING = 18;

    public static StitchPlan create(int stitches) {
        int petals = FLOWERS_PER_SIDE * FLOWERS_PER_SIDE * PETALS;
        List<StitchBlock> blocks = new ArrayList<>();
        int done = 0;
        for (int color = 0; color < PETALS; color++) {
            List<Command> commands = new ArrayList<>();
            for (int flower = 0; flower < FLOWERS_PER_SIDE * FLOWERS_PER_SIDE; flower++) {
                double x = (flower % FLOWERS_PER_SIDE - (FLOWERS_PER_SIDE - 1) / 2.0) * SPACING;
                double y = (flower / FLOWERS_PER_SIDE - (FLOWERS_PER_SIDE - 1) / 2.0) * SPACING;
                int petal = color * FLOWERS_PER_SIDE * FLOWERS_PER_SIDE + flower;
                int target = (int) ((long) stitches * (petal + 1) / petals);
                addPetal(commands, x, y, 2 * Math.PI * color / PETALS, target - done);
                done = target;
            }
            blocks.add(new StitchBlock(PecPalette.threads().get(color * 7 + 4), commands));
        }
        return new StitchPlan(blocks);
    }

    private static void addPetal(List<Command> commands, double x, double y, double angle, int stitches) {
        double length = SPACING * 0.62;
        for (int i = 0; i < stitches; i++) {
            double along = (double) i / stitches;
            double side = Math.sin(Math.PI * along) * (i % 2 == 0 ? 3.2 : -3.2);
            double distance = 1 + along * length;
            Point to = new Point(x + Math.cos(angle) * distance - Math.sin(angle) * side,
                    y + Math.sin(angle) * distance + Math.cos(angle) * side);
            if (i == 0) {
                commands.add(new Command.Trim());
                commands.add(new Command.Jump(to));
            }
            commands.add(new Command.Stitch(to));
        }
    }
}
