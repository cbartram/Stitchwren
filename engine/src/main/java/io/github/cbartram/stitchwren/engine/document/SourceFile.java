// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import java.util.List;
import java.util.Objects;

/**
 * The file that a design was read from, as it was at that moment.
 *
 * @param name     the name of the file, with its extension
 * @param format   the extension in lower case, such as pes
 * @param bytes    what was read
 * @param warnings what the reader lost or guessed, in plain language
 */
public record SourceFile(String name, String format, FileBytes bytes, List<String> warnings) {
    public SourceFile {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(bytes, "bytes");
        warnings = List.copyOf(warnings);
    }
}
