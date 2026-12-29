// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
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
        return mergeNeighbors(plan, -1);
    }

    /**
     * Like {@link #mergeNeighbors(StitchPlan)}, but where the thread goes on within this distance it isn't cut, see
     * {@link #goesOn}.
     */
    public static StitchPlan mergeNeighbors(StitchPlan plan, double sewOnMm) {
        List<StitchBlock> blocks = new ArrayList<>();
        List<Command> commands = new ArrayList<>();
        StitchBlock first = null;
        ObjectId id = ObjectId.NONE;
        boolean uncut = false;
        int afterLastStitch = 0;
        List<Integer> sewnOn = new ArrayList<>();
        for (StitchBlock block : plan.blocks()) {
            if (first != null && !first.thread().equals(block.thread())) {
                blocks.add(new StitchBlock(first.thread(), id, commands, List.of(), sewnOn));
                commands = new ArrayList<>();
                sewnOn = new ArrayList<>();
                first = null;
                uncut = false;
            }
            if (first == null) {
                first = block;
                id = block.objectId();
            } else if (uncut && block.stitchCount() > 0) {
                if (goesOn(commands.subList(afterLastStitch - 1, commands.size()), block.commands(), sewOnMm)) {
                    sewnOn.add(commands.size());
                } else {
                    commands.add(afterLastStitch, new Command.Trim());
                    uncut = false;
                }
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
            blocks.add(new StitchBlock(first.thread(), id, commands, List.of(), sewnOn));
        }
        return new StitchPlan(blocks);
    }

    /**
     * Whether the needle gets from the last stitch of the first commands to the first stitch of the next ones on a way
     * that is at most this long, without a cut.
     *
     * @param sewn commands that begin with a stitch and hold no other one
     */
    public static boolean goesOn(List<Command> sewn, List<Command> next, double mm) {
        double way = 0;
        Point needle = ((Command.Stitch) sewn.getFirst()).to();
        for (Command command : Stream.concat(sewn.stream().skip(1), next.stream()).toList()) {
            Point to = switch (command) {
                case Command.Stitch(Point at) -> at;
                case Command.Jump(Point at) -> at;
                case Command.Trim _ -> null;
            };
            if (to == null) {
                return false;
            }
            way += Grid.length(needle, to);
            needle = to;
            if (command instanceof Command.Stitch) {
                return way <= mm * 10;
            }
        }
        return false;
    }
}
