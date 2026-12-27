// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import java.util.List;

/**
 * The end of a search.
 *
 * @param machines     sorted by address
 * @param leftOut      networks of this computer that weren't searched
 * @param stoppedEarly whether the time ran out before every address was tried
 */
public record SearchOutcome(Verdict verdict, List<FoundMachine> machines, int leftOut, boolean stoppedEarly) {
    public enum Verdict {
        SEARCHED,
        /** This computer has no network to search. */
        NO_NETWORK,
        /** The system let no connection out, as a Mac does without permission. */
        BLOCKED
    }

    public SearchOutcome {
        machines = List.copyOf(machines);
    }
}
