// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** The sign of the tab "Check" never speaks for a design or a plan that wasn't checked. */
@Isolated
class TrustTest {
    private final Queue<Runnable> waiting = new ArrayDeque<>();
    private TestWindow window;

    private String check() throws Exception {
        return FxToolkit.run(() -> window.only(ToggleButton.class, button -> button.getText().equals("Check"))
                .getAccessibleText());
    }

    /** Lets the checks end that were put off. */
    private void finish() throws Exception {
        window.run(() -> {
            while (!waiting.isEmpty()) {
                waiting.remove().run();
            }
        });
        window.layout();
    }

    private void open(String... warnings) throws Exception {
        window.design(TestWindow.plan(2), List.of(warnings));
    }

    @Test
    void sayingCheckingWhileTheCheckOfAnotherDesignRuns() throws Exception {
        window = TestWindow.empty(1024, 700, Optional.empty(), waiting::add);
        open("Something was guessed.");
        assertThat(check()).isEqualTo("Check, checking");
        finish();
        assertThat(check()).isEqualTo("Check, 1 warning");

        open();
        assertThat(check()).isEqualTo("Check, checking");
        finish();
        assertThat(check()).isEqualTo("Check, no problems found");

        open("Something was guessed.");
        assertThat(check()).isEqualTo("Check, checking");
    }

    @Test
    void sayingCheckingAfterEachChange() throws Exception {
        window = TestWindow.empty(1024, 700, Optional.empty(), waiting::add);
        open();
        finish();

        window.run(() -> window.designs.recolorBlock(0, TestWindow.plan(2).blocks().get(1).thread()));
        window.layout();
        assertThat(check()).isEqualTo("Check, checking");
        finish();
        assertThat(check()).isEqualTo("Check, no problems found");

        window.run(window.designs::undo);
        window.layout();
        assertThat(check()).isEqualTo("Check, checking");
    }
}
