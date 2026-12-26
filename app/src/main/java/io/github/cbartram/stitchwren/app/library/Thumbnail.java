// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

/**
 * What a card in the library shows for a design.
 */
public sealed interface Thumbnail {
    /**
     * @param argb the pixels row by row, all of them opaque
     */
    record Picture(int width, int height, int[] argb) implements Thumbnail {
    }

    /**
     * @param reason  why the file can't be opened, in plain words
     * @param lasting whether it stays so until the file changes, unlike a file that another program holds
     */
    record Broken(String reason, boolean lasting) implements Thumbnail {
    }
}
