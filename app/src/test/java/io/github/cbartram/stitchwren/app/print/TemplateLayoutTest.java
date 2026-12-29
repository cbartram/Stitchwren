// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import static io.github.cbartram.stitchwren.app.print.PageSize.POINTS_PER_MM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.print.TemplateLayout.Fits;
import io.github.cbartram.stitchwren.app.print.TemplateLayout.Page;
import io.github.cbartram.stitchwren.app.print.TemplateLayout.TooSmall;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.text.Bidi;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TemplateLayoutTest {
    /** How far a line may reach over the edge: half its width. */
    private static final double HALF = 0.25;

    private static TemplateContent content(String name, StitchPlan plan) {
        return TemplateContent.of(name, plan, Designs.FIELD, LengthUnit.MILLIMETERS);
    }

    /** The paper less the same margin on all sides, turned when it is sideways. */
    private static PageSize printable(PaperSize paper, boolean sideways, double marginMm) {
        double width = paper.width() - 2 * marginMm * POINTS_PER_MM;
        double height = paper.height() - 2 * marginMm * POINTS_PER_MM;
        return sideways ? new PageSize(Math.floor(height), Math.floor(width))
                : new PageSize(Math.floor(width), Math.floor(height));
    }

    private static <T extends PageItem> List<T> items(Page page, Class<T> kind) {
        return page.items().stream().filter(kind::isInstance).map(kind::cast).toList();
    }

    private static List<String> texts(Fits fits) {
        return fits.pages().stream().flatMap(page -> items(page, PageItem.Text.class).stream())
                .map(PageItem.Text::text).toList();
    }

    /** Margins of 4.23 mm are those of many laser printers, and 12.7 mm is the bottom margin of some inkjets. */
    @ParameterizedTest
    @CsvSource({
        "LETTER, false, 4.23", "LETTER, true, 4.23", "A4, false, 4.23", "A4, true, 4.23",
        "LETTER, false, 12.7", "LETTER, true, 12.7", "A4, false, 12.7", "A4, true, 12.7",
        "LETTER, false, 19.05", "LETTER, true, 19.05", "A4, false, 19.05", "A4, true, 19.05",
    })
    void everythingIsInItsRealSizeAndOnThePage(PaperSize paper, boolean sideways, double margin) {
        PageSize page = printable(paper, sideways, margin);
        StitchPlan plan = Designs.rectangle(-20, -10, 30, 25, 3);

        Fits fits = (Fits) TemplateLayout.lay(content("rose.pes", plan), page, Designs.MEASURE);

        Page first = fits.pages().getFirst();
        assertThat(fits.fieldShown()).isTrue();
        List<PageItem.Line> lines = items(first, PageItem.Line.class);
        List<PageItem.Line> field = lines.stream().filter(PageItem.Line::dashed).toList();
        assertThat(field).hasSize(4);
        double left = field.stream().mapToDouble(l -> Math.min(l.x1(), l.x2())).min().orElseThrow();
        double right = field.stream().mapToDouble(l -> Math.max(l.x1(), l.x2())).max().orElseThrow();
        double top = field.stream().mapToDouble(l -> Math.min(l.y1(), l.y2())).min().orElseThrow();
        double bottom = field.stream().mapToDouble(l -> Math.max(l.y1(), l.y2())).max().orElseThrow();
        // 100 mm are 283.46 points.
        assertThat(right - left).isCloseTo(283.4646, within(0.001));
        assertThat(bottom - top).isCloseTo(283.4646, within(0.001));
        double x = (left + right) / 2;
        double y = (top + bottom) / 2;
        assertThat(lines).anySatisfy(cross -> {
            assertThat(cross.x1()).isCloseTo(x, within(0.001));
            assertThat(cross.x2()).isCloseTo(x, within(0.001));
            assertThat(cross.y2() - cross.y1()).isCloseTo(283.4646, within(0.001));
        });
        assertThat(lines).anySatisfy(cross -> {
            assertThat(cross.y1()).isCloseTo(y, within(0.001));
            assertThat(cross.y2()).isCloseTo(y, within(0.001));
            assertThat(cross.x2() - cross.x1()).isCloseTo(283.4646, within(0.001));
        });
        // 50 mm are 141.73 points, and 2 inches are 144.
        for (double ruler : new double[] {141.7323, 144}) {
            assertThat(lines).anySatisfy(line -> {
                assertThat(line.y1()).isEqualTo(line.y2());
                assertThat(line.x2() - line.x1()).isCloseTo(ruler, within(0.001));
            });
        }
        PageItem.Design design = items(first, PageItem.Design.class).getFirst();
        double pixelMm = design.pointsPerPixel() / POINTS_PER_MM;
        assertThat(pixelMm).isCloseTo(25.4 / 300, within(1e-9));
        // The picture begins at the outer edge of the thread around the first stitch, to within a pixel.
        assertThat((design.x() - x) / POINTS_PER_MM).isCloseTo(-20.2, within(pixelMm));
        assertThat((design.y() - y) / POINTS_PER_MM).isCloseTo(-10.2, within(pixelMm));
        assertThat(design.pixelWidth() * pixelMm).isCloseTo(50.4, within(2 * pixelMm));
        assertThat(design.pixelHeight() * pixelMm).isCloseTo(35.4, within(2 * pixelMm));
        assertOnThePage(fits, page);
    }

    private static void assertOnThePage(Fits fits, PageSize page) {
        for (Page sheet : fits.pages()) {
            for (PageItem item : sheet.items()) {
                double[] box = box(item);
                assertThat(box[0]).as("left of " + item).isGreaterThanOrEqualTo(-HALF);
                assertThat(box[1]).as("top of " + item).isGreaterThanOrEqualTo(-HALF);
                assertThat(box[2]).as("right of " + item).isLessThanOrEqualTo(page.width() + HALF);
                assertThat(box[3]).as("bottom of " + item).isLessThanOrEqualTo(page.height() + HALF);
            }
        }
    }

    private static double[] box(PageItem item) {
        return switch (item) {
            case PageItem.Line l -> new double[] {l.x1(), l.y1(), l.x2(), l.y2()};
            case PageItem.Swatch s -> new double[] {s.x(), s.y(), s.x() + s.size(), s.y() + s.size()};
            case PageItem.Arrow a -> new double[] {a.x() - a.size() / 2, a.y(), a.x() + a.size() / 2,
                a.y() + a.size()};
            case PageItem.Text t -> new double[] {t.x(), t.baseline() - t.size(), t.x() + t.width(),
                t.baseline() + 0.3 * t.size()};
            case PageItem.Design d -> new double[] {d.x(), d.y(), d.x() + d.pixelWidth() * d.pointsPerPixel(),
                d.y() + d.pixelHeight() * d.pointsPerPixel()};
        };
    }

    /** Text and rulers never lie on the picture or the field. */
    private static void assertNothingOverTheDesign(Fits fits) {
        Page first = fits.pages().getFirst();
        PageItem.Design design = items(first, PageItem.Design.class).getFirst();
        double[] picture = box(design);
        for (PageItem.Text text : items(first, PageItem.Text.class)) {
            double[] box = box(text);
            boolean apart = box[2] <= picture[0] || box[0] >= picture[2] || box[3] <= picture[1]
                    || box[1] >= picture[3];
            assertThat(apart).as(text.text()).isTrue();
        }
    }

    @ParameterizedTest
    @CsvSource({"LETTER, false", "LETTER, true", "A4, false", "A4, true"})
    void manyThreadsAndLongNamesStayOnThePages(PaperSize paper, boolean sideways) {
        PageSize page = printable(paper, sideways, 12.7);
        StitchPlan plan = Designs.rectangle(-49, -49, 49, 49, 150);
        String name = "A very long name of a design ".repeat(12) + ".pes";

        Fits fits = (Fits) TemplateLayout.lay(content(name, plan), page, Designs.MEASURE);

        assertThat(fits.pages().size()).isGreaterThan(1);
        List<String> threads = new ArrayList<>(texts(fits).stream().filter(t -> t.matches("\\d+\\. .*")).toList());
        assertThat(threads).hasSize(150);
        for (int i = 0; i < 150; i++) {
            assertThat(threads.get(i)).startsWith(i + 1 + ". ");
        }
        assertThat(texts(fits)).contains("Page 2 of " + fits.pages().size());
        assertThat(texts(fits).getFirst()).endsWith("...");
        assertOnThePage(fits, page);
        assertNothingOverTheDesign(fits);
    }

    @Test
    void namesTheThreadsWithTheirNumbers() {
        Fits fits = (Fits) TemplateLayout.lay(content("a.pes", Designs.rectangle(-5, -5, 5, 5, 2)),
                PaperSize.A4.previewPage(), Designs.MEASURE);

        assertThat(texts(fits)).contains("1. Thread 1, Brother 100", "2. Thread 2, Brother 101",
                "Size 10.0 × 10.0 mm, 10 stitches, 1 thread change",
                "The layout is in the middle of the sewing field, where the cross is.");
        assertThat(texts(fits)).anyMatch(text -> text.startsWith("TOP. This side is up"));
        // The words are for a towel as much as for a shirt.
        assertThat(String.join(" ", texts(fits))).contains("Lay the paper on the fabric with TOP up")
                .doesNotContain("shirt");
    }

    @Test
    void saysHowFarTheDesignIsFromTheMiddle() {
        TemplateContent content = TemplateContent.of("a.pes", Designs.rectangle(5.4, -30, 30.4, -10, 1),
                Designs.FIELD, LengthUnit.INCHES);

        Fits fits = (Fits) TemplateLayout.lay(content, PaperSize.LETTER.previewPage(), Designs.MEASURE);

        assertThat(String.join(" ", texts(fits))).contains("0.705 in right of and 0.787 in above the cross")
                .contains("Size 0.984 × 0.787 in");
    }

    @Test
    void leavesOutLineBreaksAndSignsThatTheFontsDontHave() {
        Fits fits = (Fits) TemplateLayout.lay(content("a\n\uD83E\uDDF5b.pes", Designs.rectangle(-5, -5, 5, 5, 1)),
                PaperSize.A4.previewPage(), Designs.MEASURE);

        assertThat(texts(fits).getFirst()).isEqualTo("a ?b.pes");
    }

    /** A photo paper of 4 by 6 inches holds a small design, but not the 100 mm of the field. */
    @Test
    void leavesTheFieldOutWhenOnlyItsOutlineDoesntFit() {
        PageSize photo = new PageSize(264, 408);

        Fits fits = (Fits) TemplateLayout.lay(content("a.pes", Designs.rectangle(-10, -10, 10, 10, 1)), photo,
                Designs.MEASURE);

        assertThat(fits.fieldShown()).isFalse();
        assertThat(items(fits.pages().getFirst(), PageItem.Line.class)).noneMatch(PageItem.Line::dashed);
        assertThat(String.join(" ", texts(fits))).contains("doesn't fit this paper and is left out");
        assertThat(items(fits.pages().getFirst(), PageItem.Design.class).getFirst().pointsPerPixel())
                .isCloseTo(72.0 / 300, within(1e-9));
        assertOnThePage(fits, photo);
    }

    @Test
    void asksToWriteTopWhenTheDesignFillsAllCorners() {
        Fits fits = (Fits) TemplateLayout.lay(content("a.pes", Designs.rectangle(-49, -49, 49, 49, 1)),
                PaperSize.A4.previewPage(), Designs.MEASURE);

        assertThat(texts(fits)).doesNotContain("TOP");
        assertThat(String.join(" ", texts(fits))).contains("Write TOP near the upper edge");
    }

    @Test
    void putsTheMarkInALowerCornerWhenTheUpperOnesAreTaken() {
        Fits fits = (Fits) TemplateLayout.lay(content("a.pes", Designs.rectangle(-49, -49, 49, 0, 1)),
                PaperSize.A4.previewPage(), Designs.MEASURE);

        Page page = fits.pages().getFirst();
        PageItem.Design design = items(page, PageItem.Design.class).getFirst();
        assertThat(items(page, PageItem.Text.class)).filteredOn(text -> text.text().equals("TOP")).singleElement()
                .satisfies(mark -> assertThat(mark.baseline() - mark.size()).isGreaterThan(box(design)[3]));
    }

    /** A small design without the field on a sideways page: the words above it must not reach into the text. */
    @Test
    void keepsTheWordsAboveTheDesignOutOfTheTextColumn() {
        TemplateContent content = TemplateContent.of("a.pes", Designs.rectangle(-15, -15, 15, 15, 1),
                new Bounds(-65, -90, 65, 90), LengthUnit.MILLIMETERS);

        Fits fits = (Fits) TemplateLayout.lay(content, new PageSize(769, 400), Designs.MEASURE);

        assertThat(fits.fieldShown()).isFalse();
        List<PageItem.Text> texts = items(fits.pages().getFirst(), PageItem.Text.class);
        PageItem.Text up = texts.stream().filter(t -> t.text().startsWith("TOP.")).findFirst().orElseThrow();
        PageItem.Text title = texts.getFirst();
        assertThat(up.x() + up.width()).isLessThanOrEqualTo(title.x());
    }

    /** U+202E turns the writing around, and Hebrew letters are written from right to left. */
    @Test
    void keepsTheNumberOfAThreadInFrontOfItsName() {
        String hebrew = "\u05D0\u05D3\u05D5\u05DD";
        StitchPlan plan = new StitchPlan(Stream.of("Red \u202E", hebrew)
                .map(name -> new StitchBlock(new ThreadColor(0, name, "", ""),
                        Designs.rectangle(-5, -5, 5, 5, 1).blocks().getFirst().commands()))
                .toList());

        TemplateContent content = content(hebrew + " 2.pes", plan);

        assertThat(content.threads().getFirst().text()).isEqualTo("1. Red ");
        String second = content.threads().get(1).text();
        for (String line : List.of(second, content.name())) {
            assertThat(new Bidi(line, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()).isTrue();
        }
        assertThat(second.replace("\u200E", "")).isEqualTo("2. " + hebrew);
    }

    @Test
    void asksToKeepTheCrossWhenTheOutlineIsLeftOut() {
        Fits fits = (Fits) TemplateLayout.lay(content("a.pes", Designs.rectangle(15, 15, 35, 35, 1)),
                new PageSize(264, 640), Designs.MEASURE);

        assertThat(fits.fieldShown()).isFalse();
        assertThat(String.join(" ", texts(fits))).contains("keeping the cross and the word TOP");
    }

    @Test
    void doesntSayToCutAlongTheFieldWhenTheDesignReachesOverIt() {
        Fits fits = (Fits) TemplateLayout.lay(content("a.pes", Designs.rectangle(-20, -20, 60, 20, 1)),
                PaperSize.A4.previewPage(), Designs.MEASURE);

        assertThat(String.join(" ", texts(fits))).doesNotContain("Cut out along the dashed line")
                .contains("nothing of the layout or the dashed line");
    }

    @Test
    void laysOutNothingOnAPageThatIsTooSmall() {
        PageSize card = new PageSize(200, 300);

        TooSmall result = (TooSmall) TemplateLayout.lay(content("a.pes", Designs.rectangle(-45, -45, 45, 45, 1)),
                card, Designs.MEASURE);

        assertThat(result.neededWidth()).isGreaterThan(90 * POINTS_PER_MM);
        assertThat(result.width()).isEqualTo(200);
        assertThat(result.height()).isEqualTo(300);
    }

    @Test
    void choosesTheUsualPaper() {
        assertThat(PaperSize.usualFor(Locale.US)).isEqualTo(PaperSize.LETTER);
        assertThat(PaperSize.usualFor(Locale.GERMANY)).isEqualTo(PaperSize.A4);
    }
}
