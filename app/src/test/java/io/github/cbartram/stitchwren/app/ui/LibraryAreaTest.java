// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import javafx.scene.control.Button;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryAreaTest {
    @Test
    void theFoldersAreBehindOneButtonAndEachCanBeRemoved(@TempDir Path temporary) throws Exception {
        FxToolkit.start();
        Path there = Files.createDirectory(temporary.resolve("my_designs"));
        Path gone = temporary.resolve("gone");
        SettingsStore store = new SettingsStore(Optional.of(temporary.resolve("settings")));
        remember(store, there, gone);
        LibraryArea area = FxToolkit.run(() -> new LibraryArea(store, Runnable::run,
                new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run), () -> { }, () -> { }));
        // The scan reports back on the thread of the window.
        FxToolkit.run(() -> null);

        MenuButton folders = FxToolkit.run(() -> area.getChildrenUnmodifiable().stream()
                .filter(MenuButton.class::isInstance).map(MenuButton.class::cast).findFirst().orElseThrow());
        List<String> problems = FxToolkit.run(() -> area.getChildrenUnmodifiable().stream()
                .filter(node -> node instanceof Button button && button.getStyleClass().contains("folder-problem"))
                .filter(node -> node.isVisible())
                .map(node -> ((Button) node).getText())
                .toList());

        assertThat(folders.getText()).isEqualTo("2 folders");
        assertThat(folders.getItems()).extracting(MenuItem::getText)
                .containsExactly("Why 1 folder can't be read…", null, "my_designs", "gone (can't be read)");
        assertThat(problems).containsExactly("1 folder can't be read. Show why…");

        Menu second = (Menu) folders.getItems().getLast();
        FxToolkit.run(() -> {
            second.getItems().getLast().fire();
            return null;
        });

        assertThat(folders.getText()).isEqualTo("my_designs");
    }

    private static void remember(SettingsStore store, Path... folders) throws IOException {
        Properties values = new Properties();
        for (int i = 0; i < folders.length; i++) {
            values.setProperty("folder." + i, folders[i].toString());
        }
        store.save("library", values);
    }
}
