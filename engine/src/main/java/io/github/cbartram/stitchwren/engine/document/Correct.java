// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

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
            result = new Stitched(after, follow(result, fix, after), traces(result, fix, after), Finishing.NONE);
        }
        return result;
    }

    /** What each stitch comes from. No fix changes the order of the stitches that it keeps. */
    private static List<List<Trace>> traces(Stitched before, Correction fix, StitchPlan after) {
        if (before.traces().isEmpty()) {
            return before.traces();
        }
        List<StitchBlock> blocks = before.plan().blocks();
        if (blocks.size() != after.blocks().size()) {
            // The stitches of all blocks are the same ones in the same order, only the blocks are others.
            Iterator<Trace> stitches = before.traces().stream().flatMap(List::stream).iterator();
            return after.blocks().stream()
                    .map(block -> Stream.generate(stitches::next).limit(block.stitchCount()).toList())
                    .toList();
        }
        List<List<Trace>> next = new ArrayList<>(blocks.size());
        for (int i = 0; i < blocks.size(); i++) {
            next.add(switch (fix) {
                case Correction.SplitLongStitches _ ->
                        split(blocks.get(i), before.traces().get(i), after.blocks().get(i));
                case Correction.MergeShortStitches _ ->
                        merged(blocks.get(i), before.traces().get(i), after.blocks().get(i));
                default -> before.traces().get(i);
            });
        }
        return next;
    }

    /**
     * The parts of a split stitch come from where the stitch does. A long move with the needle up became a jump, which
     * is a new way to the stitch behind it.
     */
    private static List<Trace> split(StitchBlock before, List<Trace> traces, StitchBlock after) {
        List<Point> points = points(before);
        Set<Command> old = Collections.newSetFromMap(new IdentityHashMap<>());
        old.addAll(before.commands());
        List<Trace> next = new ArrayList<>();
        boolean jumped = false;
        int at = 0;
        for (Command command : after.commands()) {
            if (command instanceof Command.Jump && !old.contains(command)) {
                jumped = true;
            } else if (command instanceof Command.Stitch(Point to)) {
                Trace trace = traces.get(at);
                if (to == points.get(at)) {
                    at++;
                }
                next.add(jumped ? new Trace(trace.part(), true) : trace);
                jumped = false;
            }
        }
        return next;
    }

    /** The traces of the stitches that stayed. */
    private static List<Trace> merged(StitchBlock before, List<Trace> traces, StitchBlock after) {
        List<Point> points = points(before);
        List<Trace> next = new ArrayList<>();
        int at = 0;
        for (Point to : points(after)) {
            while (points.get(at) != to) {
                at++;
            }
            next.add(traces.get(at++));
        }
        return next;
    }

    private static List<Point> points(StitchBlock block) {
        return block.commands().stream()
                .flatMap(command -> command instanceof Command.Stitch(Point to) ? Stream.of(to) : Stream.empty())
                .toList();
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
