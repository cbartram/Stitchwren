// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

/**
 * A line to show while something is snapped to it.
 *
 * @param axis {@link Axis#X} for an upright line at this x, {@link Axis#Y} for a level line at this y
 * @param atMm the x or y of the line
 */
public record Guide(Axis axis, double atMm) {
}
