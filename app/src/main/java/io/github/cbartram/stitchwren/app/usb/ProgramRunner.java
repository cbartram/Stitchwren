// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/** Starts a program and waits for its end. */
interface ProgramRunner {
    /**
     * Runs a program without a shell: the first entry is the program and each further entry is one argument.
     *
     * @throws ProgramTimeoutException if the program or its output doesn't end in time
     * @throws IOException             if the program can't run
     */
    Result run(List<String> command, Duration timeout) throws IOException;

    record Result(int exitCode, byte[] output, byte[] error) {
        String outputText() {
            return new String(output, StandardCharsets.UTF_8);
        }

        String errorText() {
            return new String(error, StandardCharsets.UTF_8);
        }
    }
}
