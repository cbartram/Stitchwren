// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.formats.DesignFormatException;

/** A project of a later schema version. This version can't read it, and leaves it as it is. */
public final class NewerProjectException extends DesignFormatException {
    NewerProjectException() {
        super("This project was made by a newer version of Stitchwren. It was left as it is. "
                + "Get the newest Stitchwren to open it.", 0);
    }
}
