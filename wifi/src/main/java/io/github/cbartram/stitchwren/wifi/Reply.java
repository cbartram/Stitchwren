// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

/**
 * The end of a question to a machine.
 */
public sealed interface Reply<T> {
    record Answered<T>(T value, Certificate certificate) implements Reply<T> {
    }

    record Failed<T>(Failure failure) implements Reply<T> {
    }
}
