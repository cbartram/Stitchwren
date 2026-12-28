// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Transform;

/** One thing in a document that makes stitches. */
public sealed interface DesignObject permits ImportedDesign {
    ObjectId id();

    Transform transform();
}
