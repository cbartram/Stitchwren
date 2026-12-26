// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThreadListStoreTest {
    @TempDir
    Path folder;

    private ThreadListStore store() {
        return new ThreadListStore(new SettingsStore(Optional.of(folder.resolve("settings"))));
    }

    @Test
    void remembersTheListForTheNextStart() throws Exception {
        Path file = Files.writeString(folder.resolve("mine.csv"), "Red,1,#FF0000");

        ThreadCsv.Imported imported = store().importFile(file);
        Files.delete(file);

        assertThat(store().load()).isEqualTo(imported.threads()).hasSize(1);
    }

    @Test
    void aListThatCantBeImportedLeavesTheEarlierOne() throws Exception {
        store().importFile(Files.writeString(folder.resolve("good.csv"), "Red,1,#FF0000"));
        Path bad = Files.writeString(folder.resolve("bad.csv"), "nonsense");

        assertThatThrownBy(() -> store().importFile(bad)).isInstanceOf(ThreadListException.class);
        assertThatThrownBy(() -> store().importFile(folder.resolve("gone.csv")))
                .isInstanceOf(ThreadListException.class);
        assertThat(store().load()).hasSize(1);
    }

    @Test
    void keepsNothingWithoutASettingsFolder() throws Exception {
        ThreadListStore store = new ThreadListStore(new SettingsStore(Optional.empty()));

        assertThat(store.importFile(Files.writeString(folder.resolve("a.csv"), "Red,1,#FF0000")).threads()).hasSize(1);
        assertThat(store.load()).isEmpty();
    }
}
