// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.lang.reflect.Method;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ThreadOrderSectionTest {
    @BeforeAll
    static void start() {
        FxToolkit.start();
    }

    @Test
    void tellsAScreenReaderWhatTheHintsSay() throws Exception {
        CheckBox box = FxToolkit.run(() -> box(section()));

        assertThat(box.getAccessibleHelp()).contains("Leave this off for appliqué");
    }

    @Test
    void staysWhileTheKeyboardIsOnItsSwitch() throws Exception {
        boolean[] shown = FxToolkit.run(() -> {
            ThreadOrderSection section = section();
            boolean before = section.node().isVisible();
            focus(box(section), true);
            boolean focused = section.node().isVisible();
            focus(box(section), false);
            return new boolean[] {before, focused, section.node().isVisible()};
        });

        assertThat(shown).containsExactly(false, true, false);
    }

    /** No design is open, so the section has nothing to say. */
    private static ThreadOrderSection section() {
        return new ThreadOrderSection(new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run),
                Runnable::run, new SimpleObjectProperty<>(LengthUnit.MILLIMETERS));
    }

    private static CheckBox box(ThreadOrderSection section) {
        return ((VBox) section.node()).getChildren().stream()
                .filter(CheckBox.class::isInstance)
                .map(CheckBox.class::cast)
                .findFirst()
                .orElseThrow();
    }

    /** Focus needs a window that the system shows, so the test sets what the node would be told. */
    private static void focus(Node node, boolean focused) {
        try {
            Method set = Node.class.getDeclaredMethod("setFocused", boolean.class);
            set.setAccessible(true);
            set.invoke(node, focused);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
