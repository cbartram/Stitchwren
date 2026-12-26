// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Keeps the last lines for the screen and adds all of them to a file, which
 * keeps earlier runs so that they can be compared.
 */
final class EventLog {
    private static final int VISIBLE_LINES = 10;

    private final Path file = Path.of(System.getProperty("user.home"), "stitchwren-drawlab.log");
    private final Deque<String> lines = new ArrayDeque<>();
    private PrintWriter writer;

    EventLog() {
        try {
            writer = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND), true);
        } catch (IOException e) {
            lines.add("The log file can't be written: " + e.getMessage());
        }
    }

    Path file() {
        return file;
    }

    void add(String line) {
        lines.addLast(line);
        if (lines.size() > VISIBLE_LINES) {
            lines.removeFirst();
        }
        if (writer != null) {
            writer.println(Instant.now() + " " + line);
        }
    }

    String recent() {
        return String.join("\n", lines);
    }
}
