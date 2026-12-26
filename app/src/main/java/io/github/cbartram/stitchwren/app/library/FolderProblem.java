// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import java.nio.file.Path;

/**
 * Why a library folder can't be shown completely.
 */
public record FolderProblem(Path folder, String message) {
}
