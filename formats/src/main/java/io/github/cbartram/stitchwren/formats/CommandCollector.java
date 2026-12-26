// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import io.github.cbartram.stitchwren.core.Command;
import java.util.ArrayList;
import java.util.List;

/**
 * Collects the commands of each block while reading a file, and refuses files that hold more than any real design.
 * Without a limit a damaged file could use up all memory.
 */
public final class CommandCollector {
    static final int MAX_COMMANDS = 2_000_000;
    static final int MAX_BLOCKS = 1_000;

    private final List<List<Command>> blocks = new ArrayList<>();
    private int commands;

    public CommandCollector() {
        blocks.add(new ArrayList<>());
    }

    /** @param offset the position in the file, for the error message */
    public void add(Command command, long offset) throws DesignFormatException {
        if (++commands > MAX_COMMANDS) {
            throw new DesignFormatException("The file has too many stitches to be a real design", offset);
        }
        blocks.getLast().add(command);
    }

    /** @param offset the position in the file, for the error message */
    public void startBlock(long offset) throws DesignFormatException {
        if (blocks.size() == MAX_BLOCKS) {
            throw new DesignFormatException("The file has too many thread changes to be a real design", offset);
        }
        blocks.add(new ArrayList<>());
    }

    /** One list per block, always at least one. */
    public List<List<Command>> blocks() {
        return blocks;
    }
}
