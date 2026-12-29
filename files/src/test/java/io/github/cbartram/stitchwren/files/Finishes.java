// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Holds a finished plan against the plan without the finishing. Only locks, trims before long jumps and the jump behind
 * such a trim may be new, each at an end of the thread that the fixes or the order of sewing made.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Finishes {
    /** The longest stitch of a lock, the shortest way that gets a trim and the shortest line with two locks. */
    private static final double LOCK = 7;
    private static final double TRIM_WAY = 30;
    private static final double TINY = 15;

    /**
     * One stitch of the plan without the finishing, and the way to it from the stitch before.
     *
     * @param trim    whether the thread is cut on the way
     * @param jumped  how long the jumps of the way are, in units of 0.1 mm
     * @param way     how long the whole way is
     * @param changes whether a thread change lies on the way
     */
    private record Sewn(int block, Point to, boolean trim, double jumped, double way, boolean changes) {
        boolean newEnd() {
            return trim || jumped > 0;
        }

        boolean breaks() {
            return trim || changes || jumped > 10;
        }
    }

    /** @param ends whether the first and the last stitch of the plan may be new ends too */
    static void assertOnlyLocksAndTrims(StitchPlan plan, StitchPlan finished, boolean ends) {
        List<Sewn> sewn = sewn(plan);
        assertThat(finished.blocks()).hasSameSizeAs(plan.blocks());
        int at = 0;
        for (int b = 0; b < plan.blocks().size(); b++) {
            List<Command> old = plan.blocks().get(b).commands();
            StitchBlock block = finished.blocks().get(b);
            int next = 0;
            for (int c = 0; c < block.commands().size(); c++) {
                Command command = block.commands().get(c);
                if (block.locks().contains(c)) {
                    assertLock(block.commands().subList(c, c + 4), sewn.get(at - 1).to());
                    assertThat(mayBeLocked(sewn, at - 1, ends)).as("a lock at stitch %s of %s", at - 1, plan).isTrue();
                    c += 3;
                } else if (next < old.size() && command.equals(old.get(next))) {
                    at += command instanceof Command.Stitch ? 1 : 0;
                    next++;
                } else if (command instanceof Command.Trim) {
                    Sewn after = sewn.get(at);
                    assertThat(!after.trim() && after.way() > TRIM_WAY).as("a new trim before %s", after).isTrue();
                } else {
                    Sewn after = sewn.get(at);
                    assertThat(command).isEqualTo(new Command.Jump(after.to()));
                    assertThat(after.trim() && after.jumped() == 0 && after.way() > TRIM_WAY).isTrue();
                }
            }
            assertThat(next).isEqualTo(old.size());
        }
    }

    /** Four small stitches to one place and back, twice. */
    private static void assertLock(List<Command> lock, Point end) {
        assertThat(lock.get(1)).isEqualTo(new Command.Stitch(end));
        assertThat(lock.get(3)).isEqualTo(new Command.Stitch(end));
        assertThat(lock.get(2)).isEqualTo(lock.get(0));
        assertThat(units(((Command.Stitch) lock.get(0)).to(), end)).isBetween(3.0, LOCK);
    }

    /** Whether this stitch is the first or the last of a line with a new end, on the side where that is. */
    private static boolean mayBeLocked(List<Sewn> sewn, int stitch, boolean ends) {
        int first = stitch;
        while (first > 0 && !sewn.get(first).breaks()) {
            first--;
        }
        int after = stitch + 1;
        while (after < sewn.size() && !sewn.get(after).breaks()) {
            after++;
        }
        boolean atStart = first == 0 ? ends : sewn.get(first).newEnd();
        boolean atEnd = after == sewn.size() ? ends : sewn.get(after).newEnd();
        double length = 0;
        for (int i = first + 1; i < after; i++) {
            length += units(sewn.get(i - 1).to(), sewn.get(i).to());
        }
        if (length < TINY) {
            return atStart || atEnd;
        }
        return stitch == first && atStart || stitch == after - 1 && atEnd;
    }

    private static List<Sewn> sewn(StitchPlan plan) {
        List<Sewn> sewn = new ArrayList<>();
        Point needle = null;
        boolean trim = false;
        double jumped = 0;
        int last = 0;
        for (int b = 0; b < plan.blocks().size(); b++) {
            for (Command command : plan.blocks().get(b).commands()) {
                switch (command) {
                    case Command.Trim _ -> trim = true;
                    case Command.Jump(Point to) -> {
                        jumped += needle == null ? 0 : units(needle, to);
                        needle = to;
                    }
                    case Command.Stitch(Point to) -> {
                        double way = jumped + (needle == null ? 0 : units(needle, to));
                        sewn.add(new Sewn(b, to, trim, jumped, way, b != last));
                        needle = to;
                        last = b;
                        trim = false;
                        jumped = 0;
                    }
                }
            }
        }
        return sewn;
    }

    private static double units(Point from, Point to) {
        return Math.hypot(Math.round(to.x() * 10) - Math.round(from.x() * 10),
                Math.round(to.y() * 10) - Math.round(from.y() * 10));
    }
}
