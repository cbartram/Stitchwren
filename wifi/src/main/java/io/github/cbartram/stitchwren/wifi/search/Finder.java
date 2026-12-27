// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import io.github.cbartram.stitchwren.wifi.Reply;
import java.util.function.Consumer;

/**
 * Looks for machines. Nothing happens until one of these is called, and interrupting the thread of a call ends it and
 * closes its connections.
 */
public interface Finder {
    /**
     * Searches the networks of this computer.
     *
     * @param progress gets the share of the addresses that are done, from 0 to 1, on any thread
     * @param found    gets each machine as it answers, on any thread
     */
    SearchOutcome search(Consumer<Double> progress, Consumer<FoundMachine> found) throws InterruptedException;

    /** Asks the one address that the person typed. */
    Reply<FoundMachine> ask(String address) throws InterruptedException;
}
