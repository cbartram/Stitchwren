// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

/**
 * What the finishing has to know about one stitch of a plan.
 *
 * @param part    the source block that the stitch comes from
 * @param reached whether a step gave the needle a new way to this stitch, with a jump or a cut thread
 */
record Trace(BlockRef part, boolean reached) {
}
