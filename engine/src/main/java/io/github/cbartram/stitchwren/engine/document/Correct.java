// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayList;
import java.util.List;

/** Applies the fixes of the document, and keeps track of where the blocks come from. */
final class Correct implements PlanStep {
    @Override
    public Stitched apply(Stitched before, Document document) {
        Stitched result = before;
        for (Correction fix : document.fixes()) {
            // The optimize step joins these parts itself, and can put more of them next to each other first.
            if (document.fewerThreadChanges() && fix instanceof Correction.JoinSameThread) {
                continue;
            }
            StitchPlan after = fix.apply(result.plan());
            result = new Stitched(after, follow(result, fix, after));
        }
        return result;
    }

    /** Only removing and joining blocks change which blocks there are. */
    private static List<List<BlockRef>> follow(Stitched before, Correction fix, StitchPlan after) {
        List<StitchBlock> blocks = before.plan().blocks();
        if (blocks.size() == after.blocks().size()) {
            return before.origins();
        }
        List<List<BlockRef>> next = new ArrayList<>();
        ThreadColor last = null;
        for (int i = 0; i < blocks.size(); i++) {
            StitchBlock block = blocks.get(i);
            if (fix instanceof Correction.RemoveEmptyParts) {
                if (block.stitchCount() > 0) {
                    next.add(before.origins().get(i));
                }
            } else if (block.thread().equals(last)) {
                next.getLast().addAll(before.origins().get(i));
            } else {
                next.add(new ArrayList<>(before.origins().get(i)));
                last = block.thread();
            }
        }
        return next;
    }
}
