// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

/**
 * What the finishing step did to a plan.
 *
 * @param locks ends of the thread that got a lock. Ends that had one aren't counted
 * @param trims trims that the plan has and the files of its designs don't, so also those of a join or another order
 * @param open  ends that need a lock and have none, because the machine takes no more stitches. An end that nothing can
 *              be sewn along, such as a single needle point, isn't counted
 */
public record Finishing(int locks, int trims, int open) {
    public static final Finishing NONE = new Finishing(0, 0, 0);
}
