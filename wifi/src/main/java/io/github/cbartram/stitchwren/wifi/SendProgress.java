// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

/**
 * Hears how far a send is. The calls come in this order, on the thread that sends, and only as far as the send gets.
 * Nothing here says whether the design arrived. Only {@link SendResult} does.
 *
 * <p>The calls must return at once, since the time that they take counts against the time limit of the send. Whatever
 * they throw is ignored.
 */
public interface SendProgress {
    SendProgress NONE = new SendProgress() { };

    /** The machine is asked who it is and how much room it has. Nothing of the design has left yet. */
    default void asking() {
    }

    /**
     * The design is on its way. The first call comes before the first byte leaves, with 0 as {@code sent}. From then on
     * a broken send leaves open whether the design arrived.
     */
    default void sending(long sent, long total) {
    }

    /** Everything left, and the answer of the machine is missing. */
    default void waiting() {
    }
}
