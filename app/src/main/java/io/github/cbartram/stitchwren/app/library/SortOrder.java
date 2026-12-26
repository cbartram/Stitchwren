// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import java.util.Comparator;
import java.util.Locale;

/**
 * The order of the designs in the library.
 */
public enum SortOrder {
    NAME("By name", Comparator.comparing((DesignFile design) -> design.name().toLowerCase(Locale.ROOT))
            .thenComparing(DesignFile::file)),
    NEWEST("Newest first", Comparator.comparingLong(DesignFile::modified).reversed()
            .thenComparing(DesignFile::file));

    private final String title;
    private final Comparator<DesignFile> comparator;

    SortOrder(String title, Comparator<DesignFile> comparator) {
        this.title = title;
        this.comparator = comparator;
    }

    public String title() {
        return title;
    }

    Comparator<DesignFile> comparator() {
        return comparator;
    }
}
