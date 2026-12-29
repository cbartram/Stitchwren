// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.engine.validate.Severity;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;

/**
 * One tab of the panel on the right. {@link SideTabs} shows it.
 */
interface SideTab {
    /** The word on the tab. */
    String title();

    /** What the tab holds. It gets the whole height of the panel, and scrolls by itself where it must. */
    Node content();

    /** The sign beside the word, or null for none. */
    default ReadOnlyObjectProperty<Sign> sign() {
        return new ReadOnlyObjectWrapper<Sign>().getReadOnlyProperty();
    }

    /**
     * Says that there is something to look at, or that all is well.
     *
     * @param worst the worst of what there is, or null when all is well
     * @param words what a screen reader says after the word of the tab
     */
    record Sign(Severity worst, String words) {
        /** Nothing is known yet. It is neither well nor wrong. */
        static final Sign CHECKING = new Sign(null, "checking");
    }
}
