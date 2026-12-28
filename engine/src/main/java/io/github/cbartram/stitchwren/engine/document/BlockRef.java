// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.ObjectId;

/**
 * A block of the source of an object.
 *
 * @param block its number, counted from 0
 */
public record BlockRef(ObjectId object, int block) {
}
