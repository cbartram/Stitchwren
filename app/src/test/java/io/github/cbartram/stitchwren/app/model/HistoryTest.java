// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HistoryTest {
    @Test
    void sourcesThatTheShownDocumentHoldsCostNothing() {
        Document document = Document.EMPTY.add(file(), plan(100_000));
        History history = History.EMPTY;
        for (int i = 0; i < 500; i++) {
            history = history.record("Change thread", document, document);
        }

        assertThat(history.undo()).hasSize(500);
        assertThat(history.bytes(document)).isLessThan(1024 * 1024);
    }

    @Test
    void theOldestStepsGoWhenOnlyTheHistoryHoldsTooMuch() {
        History history = History.EMPTY;
        Document document = Document.EMPTY;
        // Each step is the only one left with a design of its own, of 100,000 stitches.
        for (int i = 0; i < 20; i++) {
            Document before = document.backTo(Document.EMPTY.add(file(), plan(100_000)));
            document = Document.EMPTY.backTo(before);
            history = history.record("Take out " + i, before, document);
        }

        assertThat(history.undo().size()).isBetween(2, 12);
        assertThat(history.undo().getLast().name()).isEqualTo("Take out 19");
        assertThat(history.bytes(document)).isLessThanOrEqualTo(History.LIMIT_BYTES);
    }

    @Test
    void theNewestStepStaysHoweverLargeItIs() {
        Document before = Document.EMPTY.add(file(), plan(2_000_000));

        History history = History.EMPTY.record("Take out", before, Document.EMPTY);

        assertThat(history.undo()).hasSize(1);
    }

    private static SourceFile file() {
        return new SourceFile("large.pes", "pes", FileBytes.of(new byte[] {1}), List.of());
    }

    private static StitchPlan plan(int stitches) {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < stitches; i++) {
            commands.add(new Command.Stitch(new Point(i % 2, 0)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), commands)));
    }
}
