// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Reads one design file. The app uses {@code DesignFiles::read}.
 */
@FunctionalInterface
public interface DesignReader {
    DecodedDesign read(Path file) throws IOException, DesignFormatException;
}
