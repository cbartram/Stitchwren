// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.ToIntFunction;

/**
 * A plan as the machine sews it. A position is how many stitches are sewn, from 0 to all of them. Parts are counted
 * from 0.
 */
public final class SewOrder {
    /** The thread is cut after this many stitches, at the place of the last of them. */
    public record Trim(int after, Point at) {
    }

    /** The needle moves without sewing, after this many stitches. */
    public record Jump(int after, Point from, Point to) {
    }

    private record Change(int position, ThreadColor next) {
    }

    private final List<StitchBlock> blocks;
    /** The stitches before each part, and all of them at the end. */
    private final int[] before;
    private final List<Point> needle = new ArrayList<>();
    private final List<Trim> trims = new ArrayList<>();
    private final List<Jump> jumps = new ArrayList<>();
    private final List<Change> changes = new ArrayList<>();

    public SewOrder(StitchPlan plan) {
        this.blocks = plan.blocks();
        this.before = new int[blocks.size() + 1];
        ThreadColor last = null;
        Point here = null;
        for (int part = 0; part < blocks.size(); part++) {
            for (Command command : blocks.get(part).commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        needle.add(to);
                        here = to;
                    }
                    case Command.Jump(Point to) -> {
                        if (here != null) {
                            jumps.add(new Jump(needle.size(), here, to));
                        }
                        here = to;
                    }
                    case Command.Trim _ -> {
                        int after = needle.size();
                        if (after > 0 && (trims.isEmpty() || trims.getLast().after() != after)) {
                            trims.add(new Trim(after, needle.getLast()));
                        }
                    }
                }
            }
            before[part + 1] = needle.size();
            // A part without stitches sews nothing, so its thread is never put on.
            if (before[part + 1] > before[part]) {
                ThreadColor thread = blocks.get(part).thread();
                if (last != null && !thread.equals(last)) {
                    changes.add(new Change(before[part], thread));
                }
                last = thread;
            }
        }
    }

    public int stitches() {
        return needle.size();
    }

    public int parts() {
        return blocks.size();
    }

    /** The part of the last sewn stitch, the first one before any, and -1 without parts. */
    public int partAt(int position) {
        int stitch = Math.clamp(position, 1, Math.max(1, stitches()));
        for (int part = 0; part < parts(); part++) {
            if (stitch <= before[part + 1]) {
                return part;
            }
        }
        return parts() - 1;
    }

    public ThreadColor thread(int part) {
        return blocks.get(part).thread();
    }

    /** Where the needle went in last, or where it goes in first. Empty without stitches. */
    public Optional<Point> needle(int position) {
        return needle.isEmpty() ? Optional.empty()
                : Optional.of(needle.get(Math.clamp(position - 1, 0, needle.size() - 1)));
    }

    /** In sewing order. */
    public List<Trim> trims() {
        return trims;
    }

    /**
     * The last trims that are done of the part that is being sewn, in sewing order.
     *
     * @param most how many at most. It costs no more with more of them in the part
     */
    public List<Trim> trimsOfPartAt(int position, int most) {
        int part = partAt(position);
        if (part < 0) {
            return List.of();
        }
        int from = firstFrom(trims, Trim::after, before[part] + 1);
        int to = firstFrom(trims, Trim::after, position + 1);
        return trims.subList(Math.max(from, to - most), Math.max(from, to));
    }

    /**
     * The last jumps that are done of the part that is being sewn, in sewing order. A jump is done when a stitch after
     * it is in.
     *
     * @param most how many at most. It costs no more with more of them in the part
     */
    public List<Jump> jumpsOfPartAt(int position, int most) {
        int part = partAt(position);
        if (part < 0) {
            return List.of();
        }
        int from = firstFrom(jumps, Jump::after, before[part]);
        int to = firstFrom(jumps, Jump::after, position);
        return jumps.subList(Math.max(from, to - most), Math.max(from, to));
    }

    /** The place of the first entry that comes after this many stitches or more, in a list in sewing order. */
    private static <T> int firstFrom(List<T> list, ToIntFunction<T> after, int stitches) {
        int low = 0;
        int high = list.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (after.applyAsInt(list.get(middle)) < stitches) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /** The positions after which the machine needs another thread, in rising order. */
    public int[] changes() {
        return changes.stream().mapToInt(Change::position).toArray();
    }

    /** The thread to put on next, where the position is at a change. */
    public Optional<ThreadColor> nextThread(int position) {
        int found = Arrays.binarySearch(changes(), position);
        return found < 0 ? Optional.empty() : Optional.of(changes.get(found).next());
    }

    /** The thread of the last change that lies after one position and no later than the other, going either way. */
    public Optional<ThreadColor> changedBetween(int from, int to) {
        Change passed = null;
        for (Change change : changes) {
            boolean forward = change.position() > from && change.position() <= to;
            if (forward) {
                passed = change;
            } else if (change.position() >= to && change.position() < from) {
                return Optional.of(thread(partAt(change.position())));
            }
        }
        return Optional.ofNullable(passed).map(Change::next);
    }

    /** The end of the part before this position, or 0. */
    public int previousPart(int position) {
        for (int part = parts(); part >= 0; part--) {
            if (before[part] < position) {
                return before[part];
            }
        }
        return 0;
    }

    /** The end of the part that is sewn next, or all stitches. */
    public int nextPart(int position) {
        for (int part = 1; part <= parts(); part++) {
            if (before[part] > position) {
                return before[part];
            }
        }
        return stitches();
    }
}
