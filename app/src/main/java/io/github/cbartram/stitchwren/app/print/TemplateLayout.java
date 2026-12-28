// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import static io.github.cbartram.stitchwren.app.print.PageSize.POINTS_PER_MM;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.render.PixelArea;
import java.util.ArrayList;
import java.util.List;

/**
 * Where everything is on the pages of a template. The design, the sewing field and the two rulers are in their real
 * size, always: what doesn't fit is left to a next page or out, or nothing is laid out at all.
 *
 * <p>An upright page has the design in the middle, with the text above and below it. A sideways page has the design on
 * the left and the text on the right. The sewing field is left out when only its outline doesn't fit.
 */
public final class TemplateLayout {
    private static final double TITLE = 14;
    private static final double BODY = 9;
    private static final double LINE = 1.35;
    private static final double GAP = 10;
    /** The least width that the text and the rulers need. */
    private static final double TEXT_WIDTH = 200;
    /** The room above the design for the word that says which side is up. */
    private static final double TOP_ROOM = 24;
    private static final double THREAD_ROW = 13;
    private static final double THREAD_COLUMN = 190;
    private static final double SWATCH = 7;
    private static final double MARK_HEIGHT = 16;
    private static final String UP = "TOP. This side is up, as on the screen of the machine.";
    /** How far around the middle of the field the cross reaches at least, in millimeters. */
    private static final double LEAST_CROSS_MM = 5;
    private static final double THIN = 0.5;
    private static final int BLACK = 0;
    private static final int GRAY = 0x666666;
    /** A design this close to the middle is in the middle, in millimeters. */
    private static final double CENTERED_MM = 0.5;

    private final TemplateContent content;
    private final PageSize page;
    private final TextMeasure measure;

    private TemplateLayout(TemplateContent content, PageSize page, TextMeasure measure) {
        this.content = content;
        this.page = page;
        this.measure = measure;
    }

    public static Result lay(TemplateContent content, PageSize page, TextMeasure measure) {
        TemplateLayout layout = new TemplateLayout(content, page, measure);
        boolean upright = page.height() >= page.width();
        for (boolean field : new boolean[] {true, false}) {
            for (boolean stacked : new boolean[] {upright, !upright}) {
                Result result = layout.tryLay(field, stacked);
                if (result instanceof Fits) {
                    return result;
                }
            }
        }
        return layout.tryLay(false, upright);
    }

    private Result tryLay(boolean withField, boolean stacked) {
        Bounds box = box(withField);
        double fieldWidth = box.width() * POINTS_PER_MM;
        // The column of the design is at least as wide as the word about which side is up, which stands above it.
        double boxWidth = stacked ? fieldWidth : Math.max(fieldWidth, measure.width(UP, BODY, true));
        Point mark = withField ? topMark() : null;
        double boxHeight = box.height() * POINTS_PER_MM + TOP_ROOM;
        double textWidth = stacked ? page.width() : page.width() - boxWidth - 2 * GAP;
        double wrapAt = Math.max(TEXT_WIDTH, textWidth);
        Column above = header(wrapAt, withField);
        Column below = instructions(wrapAt, withField, mark);
        rulers(below, wrapAt);
        double neededWidth = stacked ? Math.max(boxWidth, TEXT_WIDTH) : boxWidth + 2 * GAP + TEXT_WIDTH;
        double neededHeight = stacked ? above.height + GAP + boxHeight + GAP + below.height
                : Math.max(boxHeight, above.height + GAP + below.height);
        if (neededWidth > page.width() || neededHeight > page.height()) {
            return new TooSmall(neededWidth, neededHeight, page.width(), page.height());
        }
        List<PageItem> items = new ArrayList<>();
        double textX = stacked ? 0 : boxWidth + 2 * GAP;
        above.placeAt(textX, 0, items);
        double boxX = stacked ? (page.width() - fieldWidth) / 2 : (boxWidth - fieldWidth) / 2;
        double boxY = (stacked ? above.height + GAP : 0) + TOP_ROOM;
        design(box, boxX, boxY, withField, mark, items);
        double belowY = stacked ? boxY + boxHeight - TOP_ROOM + GAP : above.height + GAP;
        below.placeAt(textX, belowY, items);
        return new Fits(pages(items, textX, belowY + below.height + GAP, textWidth), withField);
    }

    /** The part of the hoop that is on the page, in millimeters. */
    private Bounds box(boolean withField) {
        PixelArea picture = TemplatePicture.area(content.design());
        Bounds field = content.field();
        double minX = Math.min(picture.left() / picture.pixelsPerMm(), withField ? field.minX() : -LEAST_CROSS_MM);
        double minY = Math.min(picture.top() / picture.pixelsPerMm(), withField ? field.minY() : -LEAST_CROSS_MM);
        double maxX = Math.max((picture.left() + picture.width()) / picture.pixelsPerMm(),
                withField ? field.maxX() : LEAST_CROSS_MM);
        double maxY = Math.max((picture.top() + picture.height()) / picture.pixelsPerMm(),
                withField ? field.maxY() : LEAST_CROSS_MM);
        return new Bounds(minX, minY, maxX, maxY);
    }

    private void design(Bounds box, double boxX, double boxY, boolean withField, Point mark,
                        List<PageItem> items) {
        // Where the middle of the sewing field is on the page.
        double x = boxX - box.minX() * POINTS_PER_MM;
        double y = boxY - box.minY() * POINTS_PER_MM;
        PixelArea picture = TemplatePicture.area(content.design());
        double pointsPerPixel = POINTS_PER_MM / picture.pixelsPerMm();
        items.add(new PageItem.Design(x + picture.left() * pointsPerPixel, y + picture.top() * pointsPerPixel,
                picture.width(), picture.height(), pointsPerPixel));
        double left = boxX;
        double right = boxX + box.width() * POINTS_PER_MM;
        double top = boxY;
        double bottom = boxY + box.height() * POINTS_PER_MM;
        if (withField) {
            Bounds field = content.field();
            double fieldLeft = x + field.minX() * POINTS_PER_MM;
            double fieldRight = x + field.maxX() * POINTS_PER_MM;
            double fieldTop = y + field.minY() * POINTS_PER_MM;
            double fieldBottom = y + field.maxY() * POINTS_PER_MM;
            items.add(new PageItem.Line(fieldLeft, fieldTop, fieldRight, fieldTop, THIN, GRAY, true));
            items.add(new PageItem.Line(fieldRight, fieldTop, fieldRight, fieldBottom, THIN, GRAY, true));
            items.add(new PageItem.Line(fieldRight, fieldBottom, fieldLeft, fieldBottom, THIN, GRAY, true));
            items.add(new PageItem.Line(fieldLeft, fieldBottom, fieldLeft, fieldTop, THIN, GRAY, true));
        }
        if (mark != null) {
            items.add(new PageItem.Arrow(x + mark.x() + 4, y + mark.y() + 6, 7));
            items.add(new PageItem.Text(x + mark.x() + 10, y + mark.y() + 13, markWidth() - 10, "TOP", BODY, true));
        }
        items.add(new PageItem.Line(left, y, right, y, THIN, BLACK, false));
        items.add(new PageItem.Line(x, top, x, bottom, THIN, BLACK, false));
        String up = fit(UP, page.width(), BODY, true);
        double width = measure.width(up, BODY, true);
        double middle = (left + right) / 2;
        double textX = Math.clamp(middle - width / 2, 0, page.width() - width);
        items.add(new PageItem.Arrow(middle, top - TOP_ROOM + 1, 8));
        items.add(new PageItem.Text(textX, top - 5, width, up, BODY, true));
    }

    private double markWidth() {
        return measure.width("TOP", BODY, true) + 10;
    }

    /**
     * A free corner of the field for a mark that stays on the paper after it is cut out, the upper corners first.
     *
     * @return the top left corner of the mark in points from the middle of the field, or null when all are taken
     */
    private Point topMark() {
        Bounds field = content.field();
        Bounds design = content.design();
        double width = markWidth();
        double left = field.minX() * POINTS_PER_MM + 4;
        double right = field.maxX() * POINTS_PER_MM - 4 - width;
        for (double top : new double[] {field.minY() * POINTS_PER_MM,
            field.maxY() * POINTS_PER_MM - MARK_HEIGHT}) {
            for (double corner : new double[] {left, right}) {
                if (design.maxX() * POINTS_PER_MM < corner || design.minX() * POINTS_PER_MM > corner + width
                        || design.maxY() * POINTS_PER_MM < top || design.minY() * POINTS_PER_MM > top + MARK_HEIGHT) {
                    return new Point(corner, top);
                }
            }
        }
        return null;
    }

    private Column header(double width, boolean withField) {
        Column column = new Column();
        column.line(fit(content.name(), width, TITLE, true), TITLE, true);
        Bounds design = content.design();
        column.wrapped("Size " + content.unit().format(design.width(), design.height()) + ", "
                + DesignFactsViewModel.stitches(content.stitches()) + ", " + content.threadChanges()
                + (content.threadChanges() == 1 ? " thread change" : " thread changes"), width);
        column.wrapped(position(), width);
        Bounds field = content.field();
        String fieldSize = content.unit().format(field.width(), field.height());
        if (outsideField()) {
            column.wrapped("Parts of the design are outside the sewing field of " + fieldSize
                    + ". The machine can't sew it like this.", width);
        }
        column.wrapped(withField ? "The dashed line is the sewing field, " + fieldSize + "."
                : "The outline of the sewing field, " + fieldSize + ", doesn't fit this paper and is left out. "
                        + "The cross is still in the middle of the sewing field.", width);
        return column;
    }

    private boolean outsideField() {
        Bounds design = content.design();
        Bounds field = content.field();
        return design.minX() < field.minX() || design.minY() < field.minY() || design.maxX() > field.maxX()
                || design.maxY() > field.maxY();
    }

    /** Whether the design is in the middle of the sewing field, or how far off. */
    private String position() {
        Point center = content.design().center();
        List<String> off = new ArrayList<>();
        if (Math.abs(center.x()) >= CENTERED_MM) {
            off.add(content.unit().format(Math.abs(center.x())) + (center.x() < 0 ? " left of" : " right of"));
        }
        if (Math.abs(center.y()) >= CENTERED_MM) {
            off.add(content.unit().format(Math.abs(center.y())) + (center.y() < 0 ? " above" : " below"));
        }
        return off.isEmpty() ? "The design is in the middle of the sewing field, where the cross is."
                : "The design is not in the middle: its center is " + String.join(" and ", off)
                        + " the cross, which is the middle of the sewing field.";
    }

    private Column instructions(double width, boolean withField, Point mark) {
        Column column = new Column();
        String cut;
        if (!withField) {
            cut = "Cut out around the design, keeping the cross and the word TOP above them. ";
        } else {
            String write = mark != null ? "" : "Write TOP near the upper edge inside the dashed line. ";
            cut = write + (outsideField()
                    ? "Cut out around both, so that nothing of the design or the dashed line is cut off. "
                    : "Cut out along the dashed line. ");
        }
        column.wrapped(cut
                + "Lay the paper on the shirt with TOP up, and mark the fabric where the cross is. "
                + "That mark goes to the middle of the hoop.", width);
        return column;
    }

    private void rulers(Column column, double width) {
        column.space(GAP);
        column.wrapped("Measure both rulers before you use this page. If they aren't 50 mm and 2 inches long, don't "
                + "use it. If the print dialog offers a scale, set it to 100%, switch \"fit to page\" off and print "
                + "again.", width);
        ruler(column, 50 * POINTS_PER_MM, 5, "50 mm");
        ruler(column, 2 * 72, 4, "2 inches");
    }

    private void ruler(Column column, double length, int steps, String name) {
        double top = column.height + 4;
        double axis = top + 8;
        column.items.add(new PageItem.Line(0, axis, length, axis, THIN, BLACK, false));
        for (int i = 0; i <= steps; i++) {
            double x = length * i / steps;
            double tick = i == 0 || i == steps ? 8 : 4;
            column.items.add(new PageItem.Line(x, axis - tick, x, axis, THIN, BLACK, false));
        }
        column.items.add(new PageItem.Text(length + 6, axis, measure.width(name, BODY, false), name, BODY, false));
        column.height = axis + 4;
    }

    /** Puts the threads under the text, and what has no room there on further pages. */
    private List<Page> pages(List<PageItem> first, double x, double y, double width) {
        List<TemplateContent.Thread> threads = content.threads();
        List<List<PageItem>> pages = new ArrayList<>();
        pages.add(first);
        int columns = Math.max(1, (int) (width / THREAD_COLUMN));
        int rows = Math.max(0, (int) ((page.height() - y - BODY * LINE) / THREAD_ROW));
        int next = 0;
        if (rows > 0) {
            next = threadTable(first, x, y, width, columns, rows, 0, "Threads in sewing order");
        } else {
            double baseline = page.height() - 3;
            String note = fit("The threads are on the next page.", width, BODY, false);
            if (y <= baseline - BODY) {
                first.add(new PageItem.Text(x, baseline, measure.width(note, BODY, false), note, BODY, false));
            }
        }
        int pageColumns = Math.max(1, (int) (page.width() / THREAD_COLUMN));
        while (next < threads.size()) {
            Column head = new Column();
            head.line(fit(content.name(), page.width(), TITLE, true), TITLE, true);
            List<PageItem> items = new ArrayList<>();
            head.placeAt(0, 0, items);
            int pageRows = Math.max(1, (int) ((page.height() - head.height - GAP - BODY * LINE) / THREAD_ROW));
            next = threadTable(items, 0, head.height + GAP, page.width(), pageColumns, pageRows, next,
                    "Threads in sewing order, continued");
            pages.add(items);
        }
        return number(pages);
    }

    /** @return the first thread that didn't get a row */
    private int threadTable(List<PageItem> items, double x, double y, double width, int columns, int rows, int from,
                            String heading) {
        String title = fit(heading, width, BODY, true);
        items.add(new PageItem.Text(x, y + BODY, measure.width(title, BODY, true), title, BODY, true));
        double columnWidth = width / columns;
        int count = Math.min(content.threads().size() - from, columns * rows);
        // Down one column and then the next, as short as the columns can be.
        int used = Math.max(1, Math.ceilDiv(count, columns));
        for (int i = 0; i < count; i++) {
            TemplateContent.Thread thread = content.threads().get(from + i);
            double left = x + i / used * columnWidth;
            double top = y + BODY * LINE + i % used * THREAD_ROW;
            items.add(new PageItem.Swatch(left, top + 2, SWATCH, thread.rgb()));
            String text = fit(thread.text(), columnWidth - SWATCH - 12, BODY, false);
            items.add(new PageItem.Text(left + SWATCH + 4, top + BODY, measure.width(text, BODY, false), text, BODY,
                    false));
        }
        return from + count;
    }

    private List<Page> number(List<List<PageItem>> pages) {
        if (pages.size() > 1) {
            for (int i = 0; i < pages.size(); i++) {
                String text = "Page " + (i + 1) + " of " + pages.size();
                double width = measure.width(text, BODY, false);
                // At the top right, beside the title of a further page and above the text of the first one.
                if (i > 0) {
                    pages.get(i).add(new PageItem.Text(page.width() - width, TITLE * LINE + BODY, width, text, BODY,
                            false));
                }
            }
        }
        return pages.stream().map(Page::new).toList();
    }

    /** The text on one line of at most this width, shortened with three dots when it is longer. */
    private String fit(String text, double width, double size, boolean bold) {
        if (measure.width(text, size, bold) <= width) {
            return text;
        }
        int end = text.length();
        while (end > 0 && measure.width(text.substring(0, end) + "...", size, bold) > width) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /** Lines of text and rulers below each other, measured from their own top left corner. */
    private final class Column {
        private final List<PageItem> items = new ArrayList<>();
        private double height;

        void line(String text, double size, boolean bold) {
            items.add(new PageItem.Text(0, height + size, measure.width(text, size, bold), text, size, bold));
            height += size * LINE;
        }

        void wrapped(String text, double width) {
            StringBuilder line = new StringBuilder();
            for (String word : text.split(" ")) {
                String longer = line.isEmpty() ? word : line + " " + word;
                if (!line.isEmpty() && measure.width(longer, BODY, false) > width) {
                    line(line.toString(), BODY, false);
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(longer);
                }
            }
            line(fit(line.toString(), width, BODY, false), BODY, false);
        }

        void space(double space) {
            height += space;
        }

        void placeAt(double x, double y, List<PageItem> target) {
            for (PageItem item : items) {
                target.add(switch (item) {
                    case PageItem.Text t -> new PageItem.Text(x + t.x(), y + t.baseline(), t.width(), t.text(),
                            t.size(), t.bold());
                    case PageItem.Line l -> new PageItem.Line(x + l.x1(), y + l.y1(), x + l.x2(), y + l.y2(),
                            l.width(), l.rgb(), l.dashed());
                    default -> throw new IllegalStateException("Only text and lines are in a column");
                });
            }
        }
    }

    /** What laying out a template gives. */
    public sealed interface Result {
    }

    /**
     * @param fieldShown whether the outline of the sewing field is on the page
     */
    public record Fits(List<Page> pages, boolean fieldShown) implements Result {
    }

    /** The design and the rulers don't fit in their real size. All lengths are points. */
    public record TooSmall(double neededWidth, double neededHeight, double width, double height) implements Result {
    }

    /** One sheet of paper. */
    public record Page(List<PageItem> items) {
        public Page {
            items = List.copyOf(items);
        }
    }
}
