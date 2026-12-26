// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import java.util.List;
import javafx.scene.control.MenuItem;

/**
 * A part of the window that brings its own menu items. {@link MainMenu} puts them into the File and View menus.
 */
interface MenuSource {
    default List<MenuItem> fileItems() {
        return List.of();
    }

    default List<MenuItem> viewItems() {
        return List.of();
    }
}
