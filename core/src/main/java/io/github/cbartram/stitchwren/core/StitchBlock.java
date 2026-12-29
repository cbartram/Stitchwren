// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.core;

import java.util.List;
import java.util.Objects;

/**
 * Everything sewn with one thread before the machine stops for the next one.
 *
 * <p>Two blocks are equal when they sew the same, with the same thread and commands. The object they came from doesn't
 * count, because no file can hold it. Neither do the two lists that say what the finishing and the order of sewing did,
 * for the check of short stitches.
 *
 * @param objectId the object of the document that the block came from, or {@link ObjectId#NONE}
 * @param locks    the places in the commands where the four stitches of an added lock begin
 * @param sewnOn   the places in the commands where a part begins that the thread sews on into
 */
public record StitchBlock(ThreadColor thread, ObjectId objectId, List<Command> commands, List<Integer> locks,
                          List<Integer> sewnOn) {
    public StitchBlock {
        Objects.requireNonNull(thread, "thread");
        Objects.requireNonNull(objectId, "objectId");
        commands = List.copyOf(commands);
        locks = List.copyOf(locks);
        sewnOn = List.copyOf(sewnOn);
    }

    /** A block with nothing added to it. */
    public StitchBlock(ThreadColor thread, ObjectId objectId, List<Command> commands) {
        this(thread, objectId, commands, List.of(), List.of());
    }

    /** A block that came from no object. */
    public StitchBlock(ThreadColor thread, List<Command> commands) {
        this(thread, ObjectId.NONE, commands);
    }

    public StitchBlock withThread(ThreadColor next) {
        return new StitchBlock(next, objectId, commands, locks, sewnOn);
    }

    public StitchBlock withCommands(List<Command> next) {
        return new StitchBlock(thread, objectId, next);
    }

    public int stitchCount() {
        int count = 0;
        for (Command command : commands) {
            if (command instanceof Command.Stitch) {
                count++;
            }
        }
        return count;
    }

    @Override
    public boolean equals(Object other) {
        return other == this || other instanceof StitchBlock block && thread.equals(block.thread)
                && commands.equals(block.commands);
    }

    @Override
    public int hashCode() {
        return 31 * thread.hashCode() + commands.hashCode();
    }
}
