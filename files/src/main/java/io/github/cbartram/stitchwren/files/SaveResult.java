// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import java.nio.file.Path;
import java.util.List;

/** How saving a file ended. */
public sealed interface SaveResult {
    /**
     * The file is on the drive under its name, and was read back from there and compared.
     *
     * @param notes what else the person should know, in plain words
     */
    record Saved(Path file, List<String> notes) implements SaveResult {
        public Saved {
            notes = List.copyOf(notes);
        }
    }

    /** There is a file with this name already, and nobody said it may be replaced. Nothing was written. */
    record Exists(Path file) implements SaveResult {
    }

    /** @param message what happened and what is on the drive now, in plain words */
    record Failed(String message) implements SaveResult {
    }
}
