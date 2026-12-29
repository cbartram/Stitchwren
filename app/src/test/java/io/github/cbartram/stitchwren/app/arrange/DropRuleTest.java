// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DropRuleTest {
    private static final List<Path> ONE = List.of(Path.of("rose.pes"));
    private static final List<Path> TWO = List.of(Path.of("rose.pes"), Path.of("leaf.dst"));
    private static final List<Path> PROJECT = List.of(Path.of("towel.stitchwren"));

    @Test
    void withNothingOpenEveryDropOpens() {
        assertThat(DropRule.of(ONE, false, true, false).kind()).isEqualTo(DropRule.Kind.OPEN);
        assertThat(DropRule.of(ONE, false, false, false).words()).isEqualTo("Drop to open rose.pes.");
    }

    @Test
    void theHoopAddsAndTheRestOpens() {
        assertThat(DropRule.of(TWO, true, true, false))
                .isEqualTo(new DropRule(DropRule.Kind.ADD, "Drop to add 2 designs to the hoop.", TWO));
        DropRule beside = DropRule.of(ONE, true, false, false);
        assertThat(beside.kind()).isEqualTo(DropRule.Kind.OPEN);
        assertThat(beside.words()).contains("replaces", "drop it on the hoop");
    }

    @Test
    void whatIsNoDesignIsNamedAndLeftOut(@TempDir Path folder) throws IOException {
        Path notes = Path.of("notes.txt");
        Path directory = Files.createDirectory(folder.resolve("old.pes"));

        assertThat(DropRule.of(List.of(notes), true, true, false)).isEqualTo(new DropRule(DropRule.Kind.NOTHING,
                "notes.txt is not a design. Stitchwren takes .pes, .dst and .stitchwren files.", List.of()));
        assertThat(DropRule.of(List.of(directory), true, true, false).kind()).isEqualTo(DropRule.Kind.NOTHING);
        assertThat(DropRule.of(List.of(ONE.getFirst(), notes), true, true, false))
                .isEqualTo(new DropRule(DropRule.Kind.ADD,
                        "Drop to add rose.pes to the hoop. notes.txt is left out.", ONE));
        assertThat(DropRule.of(List.of(notes, ONE.getFirst(), directory), false, false, false))
                .isEqualTo(new DropRule(DropRule.Kind.OPEN,
                        "Drop to open rose.pes. notes.txt and old.pes are left out.", ONE));
    }

    @Test
    void aProjectIsAlwaysOpened() {
        assertThat(DropRule.of(PROJECT, true, true, false).kind()).isEqualTo(DropRule.Kind.OPEN);
    }

    @Test
    void aCardOfTheLibraryOnlyGoesOntoTheHoop() {
        assertThat(DropRule.of(ONE, true, false, true).kind()).isEqualTo(DropRule.Kind.NOTHING);
        assertThat(DropRule.of(ONE, true, true, true).kind()).isEqualTo(DropRule.Kind.ADD);
        assertThat(DropRule.of(ONE, false, true, true).kind()).isEqualTo(DropRule.Kind.OPEN);
    }
}
