// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * A program that {@link FileCertificateMemoryTest} starts several times at once.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class RememberingProgram {
    static final int ENTRIES = 60;

    public static void main(String[] args) {
        FileCertificateMemory memory = new FileCertificateMemory(Path.of(args[0]));
        for (int i = 0; i < ENTRIES; i++) {
            memory.remember(args[1] + i, "c".repeat(64));
            memory.recall(args[1] + i);
        }
    }
}
