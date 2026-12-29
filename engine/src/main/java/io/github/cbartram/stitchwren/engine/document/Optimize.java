// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.rules.ThreadBlocks;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Sews the parts in an order with fewer thread changes, when the document asks for it. Only parts that lie completely
 * apart change places, see {@link Groups}, so nothing can come to lie under, on or inside of something that it didn't.
 * Neighbors with the same thread then become one part.
 *
 * <p>Stops that may be there on purpose stay, and no part moves across one, see {@link Stops}. The fix that joins parts
 * with the same thread takes the stops away, but the parts still stay on their side of them.
 *
 * <p>Every part keeps its stitches. A part behind the same part as before stays as it was. One with a new neighbor, or
 * one that is joined to the part before, gets a jump to its first stitch, and the thread is cut before it. The new
 * order is taken only when it saves a thread change. It is compared with the first order in which just
 * the neighbors are joined, which wins a tie. When neither saves anything, the plan stays exactly as it was.
 */
final class Optimize implements PlanStep {
    @Override
    public Stitched apply(Stitched before, Document document) {
        if (!document.fewerThreadChanges()) {
            return before;
        }
        List<StitchBlock> blocks = before.plan().blocks();
        List<Integer> order = IntStream.range(0, blocks.size()).boxed().toList();
        BitSet walls = Stops.in(before, document);
        BitSet stops = Stops.joined(document) ? new BitSet() : walls;
        int changes = changes(blocks, order, stops);
        List<Integer> sorted = sort(blocks, below(blocks, walls));
        if (changes(blocks, sorted, stops) < changes) {
            order = sorted;
        }
        return changes(blocks, order, stops) < before.plan().threadChanges() ? sewn(before, order, stops) : before;
    }

    /**
     * For each block, the earlier ones that stay before it: the one before it in its group, which keeps the whole group
     * in order, and behind a wall all blocks before the wall.
     */
    private static List<BitSet> below(List<StitchBlock> blocks, BitSet walls) {
        int[] group = Groups.of(blocks);
        Map<Integer, Integer> last = new HashMap<>();
        List<BitSet> below = new ArrayList<>(blocks.size());
        for (int i = 0; i < blocks.size(); i++) {
            BitSet earlier = new BitSet(i);
            Integer previous = last.put(group[i], i);
            if (previous != null) {
                earlier.set(previous);
            }
            earlier.set(0, walls.previousSetBit(i - 1) + 1);
            below.add(earlier);
        }
        return below;
    }

    /** How many thread changes there are when neighbors with the same thread are one part, but for the stops. */
    private static int changes(List<StitchBlock> blocks, List<Integer> order, BitSet stops) {
        int changes = 0;
        for (int i = 1; i < order.size(); i++) {
            // Parts stay between their walls, so a stop is at the same place in every order.
            if (stops.get(i - 1) || !blocks.get(order.get(i)).thread().equals(blocks.get(order.get(i - 1)).thread())) {
                changes++;
            }
        }
        return changes;
    }

    /**
     * Takes one part after the other from those whose earlier parts are all sewn: the earliest one with the thread
     * in the needle, or else the thread that lets the most parts be sewn before the next change. A tie goes to the
     * thread of the earliest part.
     */
    private static List<Integer> sort(List<StitchBlock> blocks, List<BitSet> below) {
        int count = blocks.size();
        List<List<Integer>> above = new ArrayList<>(count);
        int[] waiting = new int[count];
        BitSet ready = new BitSet(count);
        for (int i = 0; i < count; i++) {
            above.add(new ArrayList<>());
            waiting[i] = below.get(i).cardinality();
            ready.set(i, waiting[i] == 0);
            for (int j = below.get(i).nextSetBit(0); j >= 0; j = below.get(i).nextSetBit(j + 1)) {
                above.get(j).add(i);
            }
        }
        List<Integer> order = new ArrayList<>(count);
        ThreadColor current = null;
        while (order.size() < count) {
            int next = first(blocks, ready, current);
            if (next < 0) {
                next = mostUseful(blocks, above, waiting, ready);
                current = blocks.get(next).thread();
            }
            ready.clear(next);
            order.add(next);
            for (int after : above.get(next)) {
                if (--waiting[after] == 0) {
                    ready.set(after);
                }
            }
        }
        return order;
    }

    /** The earliest ready part with this thread, or -1. */
    private static int first(List<StitchBlock> blocks, BitSet ready, ThreadColor thread) {
        for (int i = ready.nextSetBit(0); i >= 0; i = ready.nextSetBit(i + 1)) {
            if (blocks.get(i).thread().equals(thread)) {
                return i;
            }
        }
        return -1;
    }

    private static int mostUseful(List<StitchBlock> blocks, List<List<Integer>> above, int[] waiting, BitSet ready) {
        List<ThreadColor> tried = new ArrayList<>();
        int best = -1;
        int most = 0;
        for (int i = ready.nextSetBit(0); i >= 0; i = ready.nextSetBit(i + 1)) {
            ThreadColor thread = blocks.get(i).thread();
            if (!tried.contains(thread)) {
                tried.add(thread);
                int run = run(blocks, above, waiting.clone(), (BitSet) ready.clone(), thread);
                if (run > most) {
                    best = i;
                    most = run;
                }
            }
        }
        return best;
    }

    /** How many parts can be sewn with this thread before another one is needed. */
    private static int run(List<StitchBlock> blocks, List<List<Integer>> above, int[] waiting, BitSet ready,
                           ThreadColor thread) {
        int sewn = 0;
        for (int next = first(blocks, ready, thread); next >= 0; next = first(blocks, ready, thread)) {
            ready.clear(next);
            sewn++;
            for (int after : above.get(next)) {
                if (--waiting[after] == 0) {
                    ready.set(after);
                }
            }
        }
        return sewn;
    }

    private static Stitched sewn(Stitched before, List<Integer> order, BitSet stops) {
        List<StitchBlock> parts = travelled(before.plan().blocks(), order, stops);
        List<StitchBlock> blocks = new ArrayList<>(order.size());
        List<StitchBlock> untilStop = new ArrayList<>();
        List<List<BlockRef>> origins = new ArrayList<>();
        ThreadColor last = null;
        for (int i = 0; i < order.size(); i++) {
            StitchBlock block = parts.get(i);
            untilStop.add(block);
            if (block.thread().equals(last)) {
                origins.getLast().addAll(before.origins().get(order.get(i)));
            } else {
                origins.add(new ArrayList<>(before.origins().get(order.get(i))));
                last = block.thread();
            }
            if (stops.get(i) || i == order.size() - 1) {
                blocks.addAll(ThreadBlocks.mergeNeighbors(new StitchPlan(untilStop)).blocks());
                untilStop.clear();
                last = null;
            }
        }
        return new Stitched(new StitchPlan(blocks), origins);
    }

    /**
     * The parts in their new order. A part is left as it was when the needle comes to it as before: behind the same
     * part, and behind the same parts before that while they sew nothing. Any other gets a jump to its first stitch,
     * and a trim goes after the last stitch before it.
     */
    private static List<StitchBlock> travelled(List<StitchBlock> blocks, List<Integer> order, BitSet stops) {
        List<StitchBlock> parts = new ArrayList<>(order.size());
        boolean asBefore = true;
        int sewing = -1;
        for (int i = 0; i < order.size(); i++) {
            int at = order.get(i);
            StitchBlock block = blocks.get(at);
            if (i == 0) {
                asBefore = at == 0;
            } else {
                StitchBlock previous = blocks.get(order.get(i - 1));
                boolean joined = !stops.get(i - 1) && previous.thread().equals(block.thread());
                asBefore = at == order.get(i - 1) + 1 && !joined && (previous.stitchCount() > 0 || asBefore);
            }
            if (!asBefore) {
                block = block.withCommands(Travel.arriving(block.commands()));
                if (sewing >= 0) {
                    parts.set(sewing, parts.get(sewing).withCommands(Travel.cut(parts.get(sewing).commands())));
                }
            }
            parts.add(block);
            if (block.stitchCount() > 0) {
                sewing = i;
            }
        }
        return parts;
    }
}
