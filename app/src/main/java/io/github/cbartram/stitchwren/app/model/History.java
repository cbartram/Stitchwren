// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * The steps that can be undone and redone. It never changes.
 *
 * <p>Only documents are kept, never plans, which are worked out again when a step is taken. The size of a history is
 * an estimate of the memory that it alone holds: what the shown document holds too costs nothing, and what several
 * steps share counts once. When it is larger than {@link #LIMIT_BYTES}, the oldest steps go. The newest always stays.
 *
 * @param undo the states to go back to, the oldest first
 * @param redo the states that were undone, the one that is next at the end
 */
record History(List<Step> undo, List<Step> redo) {
    static final History EMPTY = new History(List.of(), List.of());
    static final long LIMIT_BYTES = 64L * 1024 * 1024;
    /* What the parts of a document take in memory, rounded up. */
    private static final long STEP_BYTES = 200;
    private static final long OBJECT_BYTES = 100;
    private static final long THREAD_BYTES = 80;
    private static final long FIX_BYTES = 40;
    private static final long COMMAND_BYTES = 56;

    /**
     * @param name     what the change was, such as "Change thread"
     * @param document the document that undoing or redoing the step goes to
     */
    record Step(String name, Document document) {
    }

    History {
        undo = List.copyOf(undo);
        redo = List.copyOf(redo);
    }

    /** With a new step, which drops the undone ones. */
    History record(String name, Document before, Document now) {
        List<Step> next = new ArrayList<>(undo);
        next.add(new Step(name, before));
        History result = new History(next, List.of());
        while (result.undo.size() > 1 && result.bytes(now) > LIMIT_BYTES) {
            // A few at a time, so that a long history isn't measured once for every step that goes.
            result = new History(result.undo.subList(1 + result.undo.size() / 16, result.undo.size()), List.of());
        }
        return result;
    }

    /** After the newest step was undone, which was done in this document. */
    History undone(Document current) {
        Step step = undo.getLast();
        return new History(undo.subList(0, undo.size() - 1), with(redo, new Step(step.name(), current)));
    }

    /** After the next undone step was done again in this document. */
    History redone(Document current) {
        Step step = redo.getLast();
        return new History(with(undo, new Step(step.name(), current)), redo.subList(0, redo.size() - 1));
    }

    /** An estimate of the bytes that are held only because of this history. */
    long bytes(Document shown) {
        Set<Object> counted = Collections.newSetFromMap(new IdentityHashMap<>());
        add(shown, counted);
        long total = 0;
        for (List<Step> steps : List.of(undo, redo)) {
            for (Step step : steps) {
                total += STEP_BYTES + add(step.document(), counted);
            }
        }
        return total;
    }

    /** The bytes of the parts of a document that weren't counted yet. */
    private static long add(Document document, Set<Object> counted) {
        long bytes = 0;
        if (counted.add(document.fixes())) {
            bytes += FIX_BYTES * document.fixes().size();
        }
        for (var object : document.objects()) {
            if (!counted.add(object)) {
                continue;
            }
            switch (object) {
                case ImportedDesign imported -> {
                    bytes += OBJECT_BYTES;
                    if (counted.add(imported.threads())) {
                        bytes += THREAD_BYTES * imported.threads().size();
                    }
                    if (counted.add(imported.file())) {
                        bytes += imported.file().bytes().size();
                    }
                    if (counted.add(imported.source())) {
                        bytes += COMMAND_BYTES * imported.source().blocks().stream()
                                .mapToLong(block -> block.commands().size())
                                .sum();
                    }
                }
            }
        }
        return bytes;
    }

    private static List<Step> with(List<Step> steps, Step last) {
        List<Step> next = new ArrayList<>(steps);
        next.add(last);
        return next;
    }
}
