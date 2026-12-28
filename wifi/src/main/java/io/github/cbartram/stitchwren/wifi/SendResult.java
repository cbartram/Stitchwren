// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.util.Optional;

/**
 * The end of a send.
 */
public sealed interface SendResult {
    /**
     * The machine took the design. It can't be read back, so it is not compared.
     *
     * @param storedAs the name that the machine gave it, when that could be told
     */
    record Accepted(Optional<String> storedAs, Certificate certificate) implements SendResult {
    }

    /** The design is certainly not on the machine. */
    record NotSent(Failure failure) implements SendResult {
    }

    /**
     * The send began and no clear answer came back, so nobody knows whether the design arrived.
     *
     * @param refused whether what came back was a refusal, which says nothing about what the machine kept
     */
    record Uncertain(String detail, boolean refused) implements SendResult {
        public Uncertain(String detail) {
            this(detail, false);
        }
    }
}
