// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The threads that a person chose, on top of a design as it was read. It only ever changes which thread a block is
 * sewn with. The stitches, the blocks and their order stay.
 *
 * @param threads the new thread of a block, by its number counted from 0
 */
public record Recolor(Map<Integer, ThreadColor> threads) {
    /** Changes nothing. */
    public static final Recolor NONE = new Recolor(Map.of());

    public Recolor {
        threads = Map.copyOf(threads);
    }

    /** The design with this layer. A layer that changes nothing gives back the very same plan. */
    public StitchPlan apply(StitchPlan original) {
        if (threads.isEmpty()) {
            return original;
        }
        List<StitchBlock> blocks = new ArrayList<>(original.blocks());
        threads.forEach((block, thread) -> {
            if (block >= 0 && block < blocks.size()) {
                blocks.set(block, new StitchBlock(thread, blocks.get(block).commands()));
            }
        });
        return new StitchPlan(blocks);
    }

    /**
     * This layer with one more choice. A block that gets back the thread it was read with leaves the layer.
     *
     * @param original the design as read
     * @param blocks   the blocks to change, counted from 0
     */
    public Recolor with(StitchPlan original, Collection<Integer> blocks, ThreadColor thread) {
        Map<Integer, ThreadColor> next = new HashMap<>(threads);
        for (int block : blocks) {
            if (block >= 0 && block < original.blocks().size()) {
                choose(next, original, block, thread);
            }
        }
        return new Recolor(next);
    }

    /**
     * This layer with every thread of the shown plan swapped for another one, all at once, so that two threads can
     * trade places.
     *
     * @param original the design as read
     * @param swaps    the new thread for a thread that the design shows now
     */
    public Recolor swapped(StitchPlan original, Map<ThreadColor, ThreadColor> swaps) {
        Map<Integer, ThreadColor> next = new HashMap<>(threads);
        List<StitchBlock> shown = apply(original).blocks();
        for (int block = 0; block < shown.size(); block++) {
            ThreadColor thread = swaps.get(shown.get(block).thread());
            if (thread != null) {
                choose(next, original, block, thread);
            }
        }
        return new Recolor(next);
    }

    /** The numbers of the blocks that are sewn with the same thread as this one, itself included. */
    public static List<Integer> sameThread(StitchPlan plan, int block) {
        ThreadColor thread = plan.blocks().get(block).thread();
        return IntStream.range(0, plan.blocks().size())
                .filter(i -> plan.blocks().get(i).thread().equals(thread))
                .boxed()
                .toList();
    }

    private static void choose(Map<Integer, ThreadColor> next, StitchPlan original, int block, ThreadColor thread) {
        if (original.blocks().get(block).thread().equals(thread)) {
            next.remove(block);
        } else {
            next.put(block, thread);
        }
    }
}
