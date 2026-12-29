// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.library.FolderProblem;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.api.io.TempDir;

/** What stays in sight and in reach in windows of different sizes. */
// The theme is one for the whole program, and the sizes depend on it.
@Isolated
class FitTest {
    private static final int[][] SIZES = {{720, 480}, {1024, 700}, {1440, 900}};
    private static final List<String> NOTICE = List.of("Something was guessed.");

    /** Folders with a design each, and the last of them missing when there is more than one. */
    private static Path settings(Path temporary, int folders) throws IOException {
        Path settings = temporary.resolve("settings" + folders);
        Properties values = new Properties();
        for (int i = 0; i < folders; i++) {
            Path folder = temporary.resolve("folder" + i);
            if (i == 0 || i < folders - 2) {
                Files.createDirectories(folder);
                // No design, so no picture of it is kept on this computer.
                Files.writeString(folder.resolve("a.pes"), "x");
            }
            values.setProperty("folder." + i, folder.toString());
        }
        new SettingsStore(Optional.of(settings)).save("library", values);
        return settings;
    }

    private static Bounds in(Node node) {
        return node.localToScene(node.getBoundsInLocal());
    }

    @Test
    void theLibraryNeverReachesOverTheTimeline(@TempDir Path temporary) throws Exception {
        for (int[] size : SIZES) {
            for (int folders : new int[] {0, 1, 5}) {
                for (boolean notice : new boolean[] {false, true}) {
                    String where = size[0] + " with " + folders + " folders" + (notice ? " and a notice" : "");
                    TestWindow window = TestWindow.empty(size[0], size[1],
                            Optional.of(settings(temporary, folders)), Runnable::run);
                    window.design(TestWindow.plan(3), notice ? NOTICE : List.of());

                    FxToolkit.run(() -> {
                        LibraryArea library = window.only(LibraryArea.class);
                        double top = in(window.only(Timeline.class)).getMinY();
                        assertThat(in(library).getMaxY()).as(where).isLessThanOrEqualTo(top + 0.5);
                        for (Node child : library.getChildrenUnmodifiable()) {
                            // A long hint of an empty library may be cut, and nothing else is.
                            if (child.isVisible() && child.isManaged() && folders > 0) {
                                assertThat(in(child).getMaxY()).as("%s %s", where, child)
                                        .isLessThanOrEqualTo(in(library).getMaxY() + 0.5);
                            }
                        }
                        if (folders > 0) {
                            DesignGrid grid = window.only(DesignGrid.class);
                            assertThat(grid.getHeight()).as(where).isGreaterThanOrEqualTo(DesignTile.HEIGHT);
                        }
                        assertThat(window.nodes().stream()
                                .filter(node -> node instanceof ScrollPane || node instanceof ListView<?>)
                                .filter(node -> isIn(node, library)))
                                .as(where).hasSize(1);
                        return null;
                    });
                }
            }
        }
    }

    private static boolean isIn(Node node, Node area) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at == area) {
                return true;
            }
        }
        return false;
    }

    @Test
    void aShortLibraryKeepsItsOrderAndItsProblemsInTheMenuOfTheFolders(@TempDir Path temporary) throws Exception {
        TestWindow window = TestWindow.empty(720, 480, Optional.of(settings(temporary, 5)), Runnable::run);

        MenuButton folders = FxToolkit.run(() -> window.only(LibraryArea.class).getChildrenUnmodifiable().stream()
                .filter(MenuButton.class::isInstance).map(MenuButton.class::cast).findFirst().orElseThrow());

        assertThat(folders.getText()).isEqualTo("2 folders can't be read");
        assertThat(FxToolkit.run(() -> folders.getItems().stream().map(MenuItem::getText).toList()))
                .contains("Why 2 folders can't be read…", "Order of the designs");
    }

    @Test
    void theReasonsAreReadInFullWithTheKeyboard() throws Exception {
        FxToolkit.start();
        String name = "x".repeat(100);
        List<FolderProblem> problems = List.of(new FolderProblem(Path.of(name), "This folder isn't there."),
                new FolderProblem(Path.of("b"), "This folder can't be read."));

        List<String> read = FxToolkit.run(() -> {
            ScrollPane pane = (ScrollPane) LibraryArea.problemsDialog(problems).getDialogPane().getContent();
            List<String> said = new ArrayList<>();
            for (Node reason : ((javafx.scene.layout.VBox) pane.getContent()).getChildren()) {
                assertThat(reason.isFocusTraversable()).isTrue();
                said.add(((javafx.scene.control.Label) reason).getAccessibleText());
            }
            return said;
        });

        assertThat(read).containsExactly(name + ": This folder isn't there.", "b: This folder can't be read.");
    }

    @Test
    void theSwitchForTheOrderAndThreePartsAreSeenWhenItIsOffered() throws Exception {
        for (int[] size : SIZES) {
            for (List<String> notice : List.of(List.<String>of(), NOTICE)) {
                TestWindow window = TestWindow.open(size[0], size[1], 0, notice);
                window.design(TestWindow.plan(12, 2), notice);
                // With a warning the check opens.
                window.run(() -> window.only(javafx.scene.control.ToggleButton.class,
                        button -> button.getText().equals("Threads")).fire());
                window.layout();

                FxToolkit.run(() -> {
                    ThreadList list = window.only(ThreadList.class);
                    CheckBox box = window.only(CheckBox.class);
                    ScrollPane below = window.only(ScrollPane.class,
                            pane -> pane.getStyleClass().contains("when-short")
                                    && pane.getParent().getStyleClass().contains("threads-tab"));
                    assertThat(box.getParent().isVisible()).isTrue();
                    assertThat(list.getHeight()).as("%s %s", size[0], notice).isGreaterThanOrEqualTo(108);
                    assertThat(in(box).getMaxY()).isLessThanOrEqualTo(in(below).getMaxY());
                    assertThat(in(below).getMaxY()).isLessThanOrEqualTo(in(window.only(Timeline.class)).getMinY());
                    return null;
                });
            }
        }
    }
}
