// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli.sewtest;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;

/**
 * Draws simple test shapes with stitches. Every separate part is locked at both ends, so it doesn't unravel.
 */
final class Pen {
    private static final double RUN_LENGTH = 2.5;
    private static final double SATIN_SPACING = 0.4;
    private static final double LOCK_LENGTH = 0.6;

    private final List<StitchBlock> blocks = new ArrayList<>();
    private ThreadColor thread;
    private List<Command> commands = new ArrayList<>();
    private Point needle;

    Pen(ThreadColor thread) {
        this.thread = thread;
    }

    /** Ends the block. The machine cuts the thread and stops for the next color. */
    Pen changeThread(ThreadColor next) {
        blocks.add(new StitchBlock(thread, commands));
        thread = next;
        commands = new ArrayList<>();
        return this;
    }

    StitchPlan finish() {
        blocks.add(new StitchBlock(thread, commands));
        return new StitchPlan(blocks);
    }

    Pen trim() {
        commands.add(new Command.Trim());
        return this;
    }

    /** Sews a closed or open outline as a running stitch. */
    Pen outline(Point... corners) {
        jumpTo(corners[0]);
        lock(corners[0], corners[1]);
        for (int i = 1; i < corners.length; i++) {
            runTo(corners[i]);
        }
        lock(needle, corners[corners.length - 2]);
        return this;
    }

    /** Sews a square outline, starting at its upper left corner. */
    Pen square(double centerX, double centerY, double size) {
        double left = centerX - size / 2;
        double top = centerY - size / 2;
        return outline(new Point(left, top), new Point(left + size, top), new Point(left + size, top + size),
                new Point(left, top + size), new Point(left, top));
    }

    /** Sews a solid bar between two points on its center line, with a running stitch underneath to hold it. */
    Pen satin(Point from, Point to, double width) {
        jumpTo(from);
        lock(from, to);
        runTo(to);
        runTo(from);
        double length = from.distanceTo(to);
        double alongX = (to.x() - from.x()) / length;
        double alongY = (to.y() - from.y()) / length;
        int steps = (int) Math.round(length / (SATIN_SPACING / 2));
        for (int i = 0; i <= steps; i++) {
            double side = i % 2 == 0 ? width / 2 : -width / 2;
            double distance = length * i / steps;
            stitch(new Point(from.x() + alongX * distance - alongY * side,
                    from.y() + alongY * distance + alongX * side));
        }
        stitch(to);
        lock(to, from);
        return this;
    }

    Pen jumpTo(Point to) {
        commands.add(new Command.Jump(to));
        return stitch(to);
    }

    Pen stitch(Point to) {
        commands.add(new Command.Stitch(to));
        needle = to;
        return this;
    }

    /** Sews a straight line in equal steps. */
    Pen runTo(Point to) {
        Point from = needle;
        int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to) / RUN_LENGTH - 1e-9));
        for (int i = 1; i <= steps; i++) {
            stitch(i == steps ? to : between(from, to, (double) i / steps));
        }
        return this;
    }

    /** Two small steps out and back, so that no hole is used more than twice. */
    private void lock(Point at, Point towards) {
        Point near = between(at, towards, LOCK_LENGTH / at.distanceTo(towards));
        Point far = between(at, towards, 2 * LOCK_LENGTH / at.distanceTo(towards));
        stitch(near).stitch(far).stitch(near).stitch(at);
    }

    private static Point between(Point from, Point to, double share) {
        return new Point(from.x() + (to.x() - from.x()) * share, from.y() + (to.y() - from.y()) * share);
    }
}
