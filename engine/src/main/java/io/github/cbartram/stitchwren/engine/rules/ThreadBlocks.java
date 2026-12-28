// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Changes to the list of blocks. The order of sewing and every needle position stay as they are.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ThreadBlocks {
    public static long countEmpty(StitchPlan plan) {
        return plan.blocks().stream().filter(block -> block.stitchCount() == 0).count();
    }

    /**
     * Removes the blocks that sew nothing. Their jumps and trims move to the start of the next block that sews, or to
     * the end of the last one. A plan that sews nothing at all stays as it is.
     */
    public static StitchPlan removeEmpty(StitchPlan plan) {
        List<StitchBlock> blocks = new ArrayList<>();
        List<Command> carried = new ArrayList<>();
        for (StitchBlock block : plan.blocks()) {
            carried.addAll(block.commands());
            if (block.stitchCount() > 0) {
                blocks.add(block.withCommands(carried));
                carried.clear();
            }
        }
        if (blocks.isEmpty()) {
            return plan;
        }
        if (!carried.isEmpty()) {
            StitchBlock last = blocks.removeLast();
            List<Command> commands = new ArrayList<>(last.commands());
            commands.addAll(carried);
            blocks.add(last.withCommands(commands));
        }
        return new StitchPlan(blocks);
    }

    /**
     * Joins neighboring blocks that use the same thread, so the machine doesn't stop between them. Two threads with
     * the same color but another name, brand or code stay apart. A trim goes right after the last stitch of the first
     * block, because the thread was cut before the next block and must not be dragged along. A joined block of more than
     * one object belongs to none.
     */
    public static StitchPlan mergeNeighbors(StitchPlan plan) {
        List<StitchBlock> blocks = new ArrayList<>();
        List<Command> commands = new ArrayList<>();
        StitchBlock first = null;
        ObjectId id = ObjectId.NONE;
        boolean uncut = false;
        int afterLastStitch = 0;
        for (StitchBlock block : plan.blocks()) {
            if (first != null && !first.thread().equals(block.thread())) {
                blocks.add(new StitchBlock(first.thread(), id, commands));
                commands = new ArrayList<>();
                first = null;
                uncut = false;
            }
            if (first == null) {
                first = block;
                id = block.objectId();
            } else if (uncut && block.stitchCount() > 0) {
                commands.add(afterLastStitch, new Command.Trim());
                uncut = false;
            }
            if (!block.objectId().equals(id)) {
                id = ObjectId.NONE;
            }
            for (Command command : block.commands()) {
                commands.add(command);
                if (command instanceof Command.Stitch) {
                    uncut = true;
                    afterLastStitch = commands.size();
                } else if (command instanceof Command.Trim) {
                    uncut = false;
                }
            }
        }
        if (first != null) {
            blocks.add(new StitchBlock(first.thread(), id, commands));
        }
        return new StitchPlan(blocks);
    }
}
