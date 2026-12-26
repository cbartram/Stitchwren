// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds small designs out of the shapes that real ones are made of.
 */
final class Designs {
    static final int RED = 0xED171F;
    static final int BLUE = 0x0A55A3;
    static final int WHITE = 0xFFFFFF;
    static final int BLACK = 0x000000;
    static final double FILL_STITCH = 3.2;

    private static final double ROW_SPACING = 0.4;

    private final List<StitchBlock> blocks = new ArrayList<>();
    private final List<Command> commands = new ArrayList<>();
    private int rgb;

    Designs(int rgb) {
        this.rgb = rgb;
    }

    /** One of everything: a satin, a fill, a jump, a trim and a running stitch in several colors. */
    static StitchPlan mixed() {
        return new Designs(RED).satin(-9, -6, 0.3, 12, 4)
                .change(BLUE).fill(-8, -1, 10, 7).jump(6, -4).satin(6, -4, 1.9, 9, 2.5).trim()
                .change(BLACK).run(-10, 7, -4, 8.5, 1, 7, 8, 9.3)
                .change(WHITE).satin(2, 1, -0.8, 8, 3)
                .plan();
    }

    Designs change(int next) {
        finishBlock();
        rgb = next;
        return this;
    }

    Designs trim() {
        commands.add(new Command.Trim());
        return this;
    }

    Designs jump(double x, double y) {
        commands.add(new Command.Jump(new Point(x, y)));
        return this;
    }

    /** Stitches to every position. */
    Designs run(double... positions) {
        for (int i = 0; i < positions.length; i += 2) {
            commands.add(new Command.Stitch(new Point(positions[i], positions[i + 1])));
        }
        return this;
    }

    /** A zigzag along a line that starts at a position. */
    Designs satin(double x, double y, double angle, double length, double width) {
        double alongX = StrictMath.cos(angle);
        double alongY = StrictMath.sin(angle);
        int steps = (int) Math.round(length / (ROW_SPACING / 2));
        for (int i = 0; i <= steps; i++) {
            double side = i % 2 == 0 ? width / 2 : -width / 2;
            double distance = length * i / steps;
            run(x + alongX * distance - alongY * side, y + alongY * distance + alongX * side);
        }
        return this;
    }

    /** Rows of long stitches, back and forth, with the needle holes of each row shifted like bricks. */
    Designs fill(double left, double top, double width, double height) {
        int rows = (int) Math.round(height / ROW_SPACING);
        for (int row = 0; row <= rows; row++) {
            double y = top + row * ROW_SPACING;
            List<Double> holes = new ArrayList<>(List.of(0.0));
            for (double x = FILL_STITCH * (1 + row % 4) / 4; x < width - 0.5; x += FILL_STITCH) {
                holes.add(x);
            }
            holes.add(width);
            for (double x : row % 2 == 0 ? holes : holes.reversed()) {
                run(left + x, y);
            }
        }
        return this;
    }

    StitchPlan plan() {
        finishBlock();
        return new StitchPlan(blocks);
    }

    PreparedPlan prepare() {
        return PreparedPlan.of(plan());
    }

    private void finishBlock() {
        if (!commands.isEmpty()) {
            blocks.add(new StitchBlock(new ThreadColor(rgb, "", "", ""), commands));
            commands.clear();
        }
    }
}
