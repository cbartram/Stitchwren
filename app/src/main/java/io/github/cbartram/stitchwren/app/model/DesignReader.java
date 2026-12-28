// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads one design file. The app uses {@link #ofFiles()}.
 */
@FunctionalInterface
public interface DesignReader {
    DecodedDesign read(Path file) throws IOException, DesignFormatException;

    /** The design with the bytes of its file. A reader that doesn't say them reads the file a second time. */
    default DesignFiles.Loaded load(Path file) throws IOException, DesignFormatException {
        DecodedDesign design = read(file);
        return new DesignFiles.Loaded(design, Files.readAllBytes(file));
    }

    /** Reads files from disk, each of them once. */
    static DesignReader ofFiles() {
        return new DesignReader() {
            @Override
            public DecodedDesign read(Path file) throws IOException, DesignFormatException {
                return DesignFiles.read(file);
            }

            @Override
            public DesignFiles.Loaded load(Path file) throws IOException, DesignFormatException {
                return DesignFiles.load(file);
            }
        };
    }
}
