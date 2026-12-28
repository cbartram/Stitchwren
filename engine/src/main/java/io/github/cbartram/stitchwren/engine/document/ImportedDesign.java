// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.Map;
import java.util.Objects;

/**
 * A design that was read from a file.
 *
 * @param file    the file as it was read
 * @param source  the stitches as read, which never change
 * @param threads another thread for a block of the source, by its number counted from 0
 */
public record ImportedDesign(ObjectId id, SourceFile file, StitchPlan source, Transform transform,
                             Map<Integer, ThreadColor> threads) implements DesignObject {
    public ImportedDesign {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(transform, "transform");
        threads = Map.copyOf(threads);
    }

    public ImportedDesign withTransform(Transform next) {
        return new ImportedDesign(id, file, source, next, threads);
    }

    public ImportedDesign withThreads(Map<Integer, ThreadColor> next) {
        return new ImportedDesign(id, file, source, transform, next);
    }
}
