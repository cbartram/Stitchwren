// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.time.Duration;

/**
 * How long to wait. A machine is slow.
 *
 * @param connect for the connection to be made
 * @param answer  for a whole question and its answer, however slowly the bytes come
 * @param upload  for a whole design and its answer
 * @param name    for everything that asks, after a design was accepted, which name the machine gave it
 */
public record Timeouts(Duration connect, Duration answer, Duration upload, Duration name) {
    /** The name is only nice to have, so the window doesn't wait long for it. */
    private static final Duration LONGEST_FOR_THE_NAME = Duration.ofSeconds(5);

    /** With a few seconds for the name, or the time of an answer where that is shorter. */
    public Timeouts(Duration connect, Duration answer, Duration upload) {
        this(connect, answer, upload,
                answer.compareTo(LONGEST_FOR_THE_NAME) < 0 ? answer : LONGEST_FOR_THE_NAME);
    }

    public static final Timeouts DEFAULT =
            new Timeouts(Duration.ofSeconds(6), Duration.ofSeconds(25), Duration.ofSeconds(120));

    /** The longest that a send can take from the first byte of the design on. */
    public Duration longestFromFirstByte() {
        return upload.plus(name);
    }
}
