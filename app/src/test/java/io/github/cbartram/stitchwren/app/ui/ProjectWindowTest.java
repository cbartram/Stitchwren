// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import java.nio.file.Path;
import java.util.List;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import org.junit.jupiter.api.Test;

class ProjectWindowTest {
    private static ButtonType action(String title) {
        return new ButtonType(title, ButtonBar.ButtonData.OTHER);
    }

    /** The texts of the buttons that Enter presses. */
    private static List<String> defaults(Alert alert) {
        return alert.getButtonTypes().stream()
                .filter(type -> ((Button) alert.getDialogPane().lookupButton(type)).isDefaultButton())
                .map(ButtonType::getText)
                .toList();
    }

    @Test
    void enterNeverReplacesOrLosesAnything() throws Exception {
        FxToolkit.start();
        Path file = Path.of("a.stitchwren").toAbsolutePath();
        List<List<String>> found = FxToolkit.run(() -> List.of(
                defaults(ProjectActions.changedQuestion(null, file, action("x"), action("y"))),
                defaults(ProjectActions.unreadableQuestion(null, file, action("x"), action("y"))),
                defaults(ProjectActions.missingQuestion(null, file, action("x"), action("y"))),
                defaults(ProjectActions.driveQuestion(null, file, action("x"), action("y"))),
                defaults(ProjectActions.overwriteQuestion(null, file, action("x"))),
                defaults(ProjectActions.closeQuestion(null, action("x")))));

        assertThat(found).allSatisfy(buttons -> assertThat(buttons).containsExactly("Cancel"));
        assertThat(FxToolkit.run(() -> defaults(DiscardQuestion.create(null,
                new DesignViewModel.Unsaved("a", List.of("b")), action("Discard"), action("Save project")))))
                .containsExactly("Keep this design");
    }

    @Test
    void theTitleSaysWhenSomethingIsUnsaved() {
        assertThat(MainWindow.windowTitle("a.pes", false, false)).isEqualTo("a.pes (Stitchwren)");
        assertThat(MainWindow.windowTitle("a.pes", true, false)).isEqualTo("*a.pes (Stitchwren)");
        assertThat(MainWindow.windowTitle("a.pes", true, true)).isEqualTo("a.pes, edited (Stitchwren)");
    }

    @Test
    void theLibraryCountsProjectsApart() {
        assertThat(LibraryArea.counted(4, 1, 4)).isEqualTo("3 designs, 1 project");
        assertThat(LibraryArea.counted(1, 0, 1)).isEqualTo("1 design");
        assertThat(LibraryArea.counted(2, 2, 2)).isEqualTo("2 projects");
        assertThat(LibraryArea.counted(4, 1, 2)).isEqualTo("2 shown of 3 designs, 1 project");
    }

    @Test
    void aLongPathIsShortInTheListOfTheLastProjects() {
        Path deep = Path.of("a".repeat(60), "b".repeat(60), "c".repeat(60) + ".stitchwren");

        String title = ProjectActions.recentTitle(deep);

        assertThat(title.length()).isLessThanOrEqualTo(83);
        assertThat(title).contains(".stitchwren (");
    }
}
