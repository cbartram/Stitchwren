// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import java.nio.file.Path;

/**
 * A design found in a library folder. Another size or time means that the file has changed.
 *
 * @param modified when it was last changed, in milliseconds since 1970
 */
public record DesignFile(Path file, long size, long modified) {
    public String name() {
        return file.getFileName().toString();
    }
}
