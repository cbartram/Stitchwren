// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.drawlab;

enum DrawMode {
    CANVAS("A. Canvas"),
    TILES("B. Java2D tiles");

    private final String title;

    DrawMode(String title) {
        this.title = title;
    }

    String title() {
        return title;
    }
}
