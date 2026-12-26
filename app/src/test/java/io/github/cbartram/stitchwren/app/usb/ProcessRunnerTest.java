// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Starts small Java programs. The time limits are far above what they need, so that a slow computer passes too. */
@Timeout(value = 45, unit = TimeUnit.SECONDS)
class ProcessRunnerTest {
    private final ProcessRunner runner = new ProcessRunner();

    @TempDir
    Path temporary;

    @Test
    void passesEachArgumentAsItIsWithoutAShell() throws IOException {
        var result = runner.run(command("echo", "; rm -rf ~", "$(reboot) && %PATH%"), Duration.ofSeconds(30));

        assertThat(result.exitCode()).isZero();
        assertThat(result.outputText().lines()).containsExactly("; rm -rf ~", "$(reboot) && %PATH%");
    }

    @Test
    void stopsAProgramThatHangsAndItsChild() throws Exception {
        Path id = temporary.resolve("child");

        assertThatThrownBy(() -> runner.run(command("hang", id.toString()), Duration.ofSeconds(8)))
                .isInstanceOf(ProgramTimeoutException.class);

        var child = ProcessHandle.of(Long.parseLong(Files.readString(id)));
        if (child.isPresent()) {
            child.get().onExit().get(20, TimeUnit.SECONDS);
        }
    }

    @Test
    void endsWhenAChildKeepsTheOutputOpen() throws IOException {
        Path id = temporary.resolve("child");

        try {
            assertThatThrownBy(() -> runner.run(command("leave", id.toString()), Duration.ofSeconds(8)))
                    .isInstanceOf(ProgramTimeoutException.class);
        } finally {
            if (Files.exists(id)) {
                ProcessHandle.of(Long.parseLong(Files.readString(id))).ifPresent(ProcessHandle::destroyForcibly);
            }
        }
    }

    @Test
    void saysSoWhenAProgramIsMissing() {
        String missing = temporary.resolve("nothing").toString();

        assertThatThrownBy(() -> runner.run(List.of(missing), Duration.ofSeconds(5))).isInstanceOf(IOException.class);
    }

    private static List<String> command(String... args) {
        List<String> command = new ArrayList<>(List.of(Programs.java(), "-cp", Programs.location(),
                Programs.class.getName()));
        command.addAll(List.of(args));
        return command;
    }
}
