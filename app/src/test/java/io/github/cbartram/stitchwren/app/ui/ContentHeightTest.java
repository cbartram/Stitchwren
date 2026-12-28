// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

class ContentHeightTest {
    @Test
    void theDialogIsTallerOnlyWhereTheScreenHasRoom() {
        assertThat(ExportDialog.contentHeight(1400)).isEqualTo(650);
        assertThat(ExportDialog.contentHeight(728)).isEqualTo(598);
        assertThat(ExportDialog.contentHeight(360)).isEqualTo(300);
    }

    @Test
    void theDialogStaysOnTheScreenThatTheMainWindowIsOn() {
        Rectangle2D screen = new Rectangle2D(1920, 0, 1366, 720);

        assertThat(ExportDialog.keptInside(new Rectangle2D(3000, 500, 524, 700), screen))
                .isEqualTo(new Point2D(2762, 20));
        assertThat(ExportDialog.keptInside(new Rectangle2D(1800, -50, 524, 700), screen))
                .isEqualTo(new Point2D(1920, 0));
        assertThat(ExportDialog.keptInside(new Rectangle2D(2000, 10, 524, 700), screen))
                .isEqualTo(new Point2D(2000, 10));
        assertThat(ExportDialog.keptInside(new Rectangle2D(2000, 100, 524, 900), screen))
                .isEqualTo(new Point2D(2000, 0));
    }
}
