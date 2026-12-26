// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import java.util.List;

/**
 * A thread list that can't be imported. Every problem is a sentence for the person at the screen.
 */
public final class ThreadListException extends Exception {
    private final List<String> problems;

    ThreadListException(String problem) {
        this(List.of(problem));
    }

    ThreadListException(List<String> problems) {
        super(String.join(" ", problems));
        this.problems = List.copyOf(problems);
    }

    public List<String> problems() {
        return problems;
    }
}
