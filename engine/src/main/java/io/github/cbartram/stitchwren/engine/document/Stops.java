// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.BitSet;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The stops that a designer may have put there on purpose, mostly for appliqué: two parts of a file that follow each
 * other with the same thread. The person lays fabric down or trims it while the machine waits, so no part moves from
 * one side of such a stop to the other. Parts that only got the same thread by a change of the person don't count.
 *
 * <p>A DST file names no threads, and neither do the parts of a file that the reader gave placeholders. There every
 * stop may be such a stop.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Stops {
    /** Whether an order with fewer thread changes keeps stops of this document. */
    public static boolean kept(Document document) {
        return !joined(document) && document.objects().stream()
                .anyMatch(object -> switch (object) {
                    case ImportedDesign design -> !of(design).isEmpty();
                });
    }

    /** Whether the person asked for parts with the same thread to be joined, which takes the stops away. */
    static boolean joined(Document document) {
        return document.fixes().contains(new Correction.JoinSameThread());
    }

    /**
     * The places in a plan that no part may cross: bit {@code i} stands for the stop between block {@code i} and the
     * next one.
     */
    static BitSet in(Stitched plan, Document document) {
        BitSet stops = new BitSet();
        for (int i = 0; i + 1 < plan.origins().size(); i++) {
            BlockRef before = plan.origins().get(i).getLast();
            BlockRef after = plan.origins().get(i + 1).getFirst();
            if (before.object().equals(after.object())
                    && document.object(before.object()).orElseThrow() instanceof ImportedDesign design) {
                int stop = of(design).nextSetBit(before.block());
                stops.set(i, stop >= 0 && stop < after.block());
            }
        }
        return stops;
    }

    /** Bit {@code i} stands for a stop to keep between block {@code i} of the source and the next one. */
    private static BitSet of(ImportedDesign design) {
        List<StitchBlock> blocks = design.source().blocks();
        BitSet stops = new BitSet();
        if (design.file().format().equals("dst")
                || design.file().warnings().stream().anyMatch(warning -> warning.contains("placeholder"))) {
            stops.set(0, Math.max(0, blocks.size() - 1));
            return stops;
        }
        int last = -1;
        for (int i = 0; i < blocks.size(); i++) {
            // A part that sews nothing is a stop of its own, so the parts that sew are compared across it.
            if (blocks.get(i).stitchCount() > 0) {
                if (last >= 0 && blocks.get(last).thread().equals(blocks.get(i).thread())) {
                    stops.set(last, i);
                }
                last = i;
            }
        }
        return stops;
    }
}
