// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Answers in place of the programs and keeps what was asked. Nothing is started. */
final class FakeRunner implements ProgramRunner {
    final List<List<String>> commands = new ArrayList<>();
    private final Function<List<String>, Object> answers;

    /** @param answers gives a {@link Result}, the text of a successful one, or an exception to throw */
    FakeRunner(Function<List<String>, Object> answers) {
        this.answers = answers;
    }

    @Override
    public Result run(List<String> command, Duration timeout) throws IOException {
        commands.add(command);
        return switch (answers.apply(command)) {
            case Result result -> result;
            case String text -> result(0, text);
            case IOException failure -> throw failure;
            case null, default -> throw new AssertionError("Unexpected command " + command);
        };
    }

    static Result result(int exitCode, String text) {
        return new Result(exitCode, text.getBytes(StandardCharsets.UTF_8), new byte[0]);
    }
}
