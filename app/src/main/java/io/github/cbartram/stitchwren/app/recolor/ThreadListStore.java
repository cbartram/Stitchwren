// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Remembers the imported thread list as a copy of its file in the settings folder.
 */
public record ThreadListStore(SettingsStore settings) {
    private static final String FILE = "my-threads.csv";

    /** The remembered list, empty when there is none or it can't be read any more. */
    public List<ThreadColor> load() {
        if (settings.folder().isEmpty()) {
            return List.of();
        }
        Path file = settings.folder().get().resolve(FILE);
        try {
            return Files.isRegularFile(file) ? ThreadCsv.read(bytes(file)).threads() : List.of();
        } catch (IOException | ThreadListException e) {
            return List.of();
        }
    }

    /**
     * Reads a list that the person chose, and remembers it when it is good. A list that can't be imported leaves the
     * earlier one.
     *
     * @return the threads, with a note when they could not be remembered
     */
    public ThreadCsv.Imported importFile(Path file) throws ThreadListException {
        byte[] content;
        try {
            if (!Files.isRegularFile(file)) {
                throw new ThreadListException("The file isn't there, or it isn't a file.");
            }
            content = bytes(file);
        } catch (NoSuchFileException e) {
            throw new ThreadListException("The file isn't there. It may have been moved, renamed or deleted.");
        } catch (IOException e) {
            throw new ThreadListException("The computer didn't allow reading the file. "
                    + "Another program may be using it.");
        }
        ThreadCsv.Imported imported = ThreadCsv.read(content);
        try {
            save(content);
            return imported;
        } catch (IOException e) {
            List<String> notes = new ArrayList<>(imported.notes());
            notes.add("The list couldn't be saved, so it is gone when you close Stitchwren.");
            return new ThreadCsv.Imported(imported.threads(), notes);
        }
    }

    /** Reads one byte more than a list may have, so that a huge file is refused without being loaded. */
    private static byte[] bytes(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return in.readNBytes(ThreadCsv.MAX_FILE_SIZE + 1);
        }
    }

    private void save(byte[] content) throws IOException {
        if (settings.folder().isEmpty()) {
            return;
        }
        Path folder = settings.folder().get();
        Files.createDirectories(folder);
        Path temporary = Files.createTempFile(folder, "my-threads", ".tmp");
        try {
            Files.write(temporary, content);
            Files.move(temporary, folder.resolve(FILE), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
