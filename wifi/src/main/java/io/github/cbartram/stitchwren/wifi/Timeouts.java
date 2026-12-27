// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.time.Duration;

/**
 * How long to wait. A machine is slow.
 *
 * @param connect for the connection to be made
 * @param answer  for a whole question and its answer, however slowly the bytes come
 * @param upload  for a whole design and its answer
 */
public record Timeouts(Duration connect, Duration answer, Duration upload) {
    public static final Timeouts DEFAULT =
            new Timeouts(Duration.ofSeconds(6), Duration.ofSeconds(25), Duration.ofSeconds(120));
}
