// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;

class BuildVersionTest {
    @Test
    void printsTheVersionOfTheProject() {
        var out = new StringWriter();
        var exitCode = StitchwrenCli.commandLine().setOut(new PrintWriter(out, true)).execute("--version");

        assertThat(exitCode).isZero();
        assertThat(out.toString().strip()).isEqualTo("stitchwren " + System.getProperty("stitchwren.version"));
    }
}
