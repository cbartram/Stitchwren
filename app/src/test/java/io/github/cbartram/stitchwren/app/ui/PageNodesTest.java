// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import atlantafx.base.theme.CupertinoDark;
import atlantafx.base.theme.CupertinoLight;
import com.sun.javafx.scene.NodeHelper;
import com.sun.javafx.sg.prism.NGNode;
import com.sun.prism.j2d.PrismPrintGraphics;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.print.PageItem;
import io.github.cbartram.stitchwren.app.print.PageSize;
import io.github.cbartram.stitchwren.app.print.PaperSize;
import io.github.cbartram.stitchwren.app.print.TemplateContent;
import io.github.cbartram.stitchwren.app.print.TemplateLayout;
import io.github.cbartram.stitchwren.app.print.TemplatePicture;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;
import javafx.application.Application;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;

/**
 * Draws a page into a picture the way JavaFX 25 draws it for a printer, and measures it there. No printer and no
 * window take part. It needs the JavaFX toolkit, so it is skipped where that doesn't start.
 */
class PageNodesTest {
    private static final double DOTS_PER_MM = 300 / 25.4;
    private static final double DOTS_PER_POINT = 300.0 / 72;

    /** A square of 50 mm, up and to the right of the middle, with a red mark inside its upper left corner. */
    private static StitchPlan plan() {
        List<Command> square = new ArrayList<>(List.of(new Command.Jump(new Point(-10, -30))));
        for (Point corner : List.of(new Point(-10, -30), new Point(40, -30), new Point(40, 20),
                new Point(-10, 20), new Point(-10, -30))) {
            square.add(new Command.Stitch(corner));
        }
        List<Command> mark = List.of(new Command.Jump(new Point(-6, -26)), new Command.Stitch(new Point(-6, -26)),
                new Command.Stitch(new Point(4, -26)));
        return new StitchPlan(List.of(
                new StitchBlock(new ThreadColor(0x0000E0, "Blue", "", ""), square),
                new StitchBlock(new ThreadColor(0xE00000, "Red", "", ""), mark)));
    }

    @Test
    void thePrinterGetsEveryPartInItsSizeAndPlaceUnderEveryTheme() throws Exception {
        FxToolkit.start();
        for (String theme : new String[] {null, new CupertinoLight().getUserAgentStylesheet(),
            new CupertinoDark().getUserAgentStylesheet()}) {
            FxToolkit.run(() -> {
                Application.setUserAgentStylesheet(theme);
                try {
                    check(theme);
                } finally {
                    Application.setUserAgentStylesheet(null);
                }
                return null;
            });
        }
    }

    private static void check(String theme) {
        StitchPlan plan = plan();
        TemplateContent content = TemplateContent.of("Square.pes", plan, new Bounds(-50, -50, 50, 50),
                LengthUnit.MILLIMETERS);
        PageSize size = PaperSize.A4.previewPage();
        TemplateLayout.Page page = ((TemplateLayout.Fits) TemplateLayout.lay(content, size, PageNodes::textWidth))
                .pages().getFirst();
        BufferedImage sheet = asPrinted(page, size, PageNodes.image(TemplatePicture.render(plan, false)));
        String where = "under " + theme;

        // Black on white paper: every line of text, and the arrows that point up.
        for (PageItem item : page.items()) {
            if (item instanceof PageItem.Text text) {
                assertThat(darkPixels(sheet, text.x(), text.baseline() - text.size(), text.width(), text.size()))
                        .as("%s %s", text.text(), where).isGreaterThan(10);
            } else if (item instanceof PageItem.Arrow arrow) {
                assertThat(darkPixels(sheet, arrow.x() - 1, arrow.y() + arrow.size() / 2, 2, 2))
                        .as("arrow %s", where).isPositive();
            }
        }

        int[] rulers = blackRuns(sheet, 50, 2 * 25.4);
        assertThat(rulers).as("rows of the rulers %s", where).doesNotContain(-1);
        int crossY = blackRuns(sheet, 100)[0];
        int crossX = blackColumn(sheet, 100, rulers[0]);
        assertThat(crossY).isPositive();
        assertThat(crossX).isPositive();

        Rectangle square = colored(sheet, rulers[0], rgb -> (rgb & 0xFF) > 150 && (rgb >> 16 & 0xFF) < 100);
        assertThat(square.width / DOTS_PER_MM).as("width " + where).isCloseTo(50.4, within(0.3));
        assertThat(square.height / DOTS_PER_MM).as("height " + where).isCloseTo(50.4, within(0.3));
        assertThat((square.x - crossX) / DOTS_PER_MM).as("left edge " + where).isCloseTo(-10.2, within(0.3));
        assertThat((square.y - crossY) / DOTS_PER_MM).as("upper edge " + where).isCloseTo(-30.2, within(0.3));
        Rectangle mark = colored(sheet, rulers[0], rgb -> (rgb >> 16 & 0xFF) > 150 && (rgb & 0xFF) < 100);
        assertThat((mark.getCenterX() - crossX) / DOTS_PER_MM).as("mark " + where).isCloseTo(-1, within(0.5));
        assertThat((mark.getCenterY() - crossY) / DOTS_PER_MM).as("mark " + where).isCloseTo(-26, within(0.5));
    }

    /** What {@code J2DPrinterJob} does with a node: a scene of its own, a layout, and the printing graphics. */
    private static BufferedImage asPrinted(TemplateLayout.Page page, PageSize size,
                                           WritableImage design) {
        Group root = PageNodes.create(page, design);
        new Scene(root);
        NodeHelper.layoutNodeForPrinting(root);
        BufferedImage sheet = new BufferedImage((int) (size.width() * DOTS_PER_POINT),
                (int) (size.height() * DOTS_PER_POINT), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = sheet.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        graphics.scale(DOTS_PER_POINT, DOTS_PER_POINT);
        NGNode peer = NodeHelper.getPeer(root);
        peer.render(new PrismPrintGraphics(graphics, (int) size.width(), (int) size.height()));
        graphics.dispose();
        return sheet;
    }

    private static boolean black(int rgb) {
        return (rgb >> 16 & 0xFF) < 90 && (rgb >> 8 & 0xFF) < 90 && (rgb & 0xFF) < 90;
    }

    /** The number of dark pixels in a rectangle given in points. */
    private static int darkPixels(BufferedImage sheet, double x, double y, double width, double height) {
        int count = 0;
        for (int row = (int) (y * DOTS_PER_POINT); row < (y + height) * DOTS_PER_POINT; row++) {
            for (int column = (int) (x * DOTS_PER_POINT); column < (x + width) * DOTS_PER_POINT; column++) {
                if (row >= 0 && column >= 0 && row < sheet.getHeight() && column < sheet.getWidth()
                        && black(sheet.getRGB(column, row))) {
                    count++;
                }
            }
        }
        return count;
    }

    /** For each length, the first row with a black line of that length, or -1. */
    private static int[] blackRuns(BufferedImage sheet, double... millimeters) {
        int[] rows = new int[millimeters.length];
        Arrays.fill(rows, -1);
        for (int y = 0; y < sheet.getHeight(); y++) {
            int run = 0;
            for (int x = 0; x <= sheet.getWidth(); x++) {
                if (x < sheet.getWidth() && black(sheet.getRGB(x, y))) {
                    run++;
                    continue;
                }
                for (int i = 0; i < rows.length; i++) {
                    if (rows[i] < 0 && Math.abs(run - millimeters[i] * DOTS_PER_MM) <= 3) {
                        rows[i] = y;
                    }
                }
                run = 0;
            }
        }
        return rows;
    }

    /** The first column above a row with a black line of this length, or -1. */
    private static int blackColumn(BufferedImage sheet, double millimeters, int below) {
        for (int x = 0; x < sheet.getWidth(); x++) {
            int run = 0;
            for (int y = 0; y < below; y++) {
                run = black(sheet.getRGB(x, y)) ? run + 1 : 0;
                if (run >= millimeters * DOTS_PER_MM - 3) {
                    return x;
                }
            }
        }
        return -1;
    }

    private static Rectangle colored(BufferedImage sheet, int below, IntPredicate color) {
        Rectangle found = null;
        for (int y = 0; y < below; y++) {
            for (int x = 0; x < sheet.getWidth(); x++) {
                if (color.test(sheet.getRGB(x, y))) {
                    if (found == null) {
                        found = new Rectangle(x, y, 1, 1);
                    } else {
                        found.add(new Rectangle(x, y, 1, 1));
                    }
                }
            }
        }
        assertThat(found).as("a part of the design").isNotNull();
        return found;
    }
}
