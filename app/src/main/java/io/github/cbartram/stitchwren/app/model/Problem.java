// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

/**
 * Something that went wrong, in words for the person at the screen.
 */
public record Problem(String title, String detail) {
}
