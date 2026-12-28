// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.print.PageItem;
import io.github.cbartram.stitchwren.app.print.TemplateLayout;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The nodes of one page, where one unit is one point. The preview and the printer get the same ones.
 *
 * <p>Every color is set here. JavaFX prints a page in a scene of its own with the style of the app, so a color that is
 * left open would be white on white paper in the dark theme.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class PageNodes {
    /**
     * A font that Java finds by its name on a Mac and on Windows. JavaFX prints text with the font of the same name in
     * Java2D, which doesn't find the font of the system on a Mac.
     */
    private static final String FONT = "Arial";

    static double textWidth(String text, double size, boolean bold) {
        Text node = new Text(text);
        node.setFont(font(size, bold));
        return node.getLayoutBounds().getWidth();
    }

    static WritableImage image(BufferedImage picture) {
        int width = picture.getWidth();
        int height = picture.getHeight();
        int[] pixels = ((DataBufferInt) picture.getRaster().getDataBuffer()).getData();
        WritableImage image = new WritableImage(width, height);
        // The picture has no transparency, although its alpha bytes may be empty.
        int[] opaque = new int[width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                opaque[x] = 0xFF000000 | pixels[y * width + x];
            }
            image.getPixelWriter().setPixels(0, y, width, 1, PixelFormat.getIntArgbInstance(), opaque, 0, width);
        }
        return image;
    }

    /** A new group, because a node that was printed can't be shown anywhere else. */
    static Group create(TemplateLayout.Page page, WritableImage design) {
        Group group = new Group();
        for (PageItem item : page.items()) {
            group.getChildren().add(node(item, design));
        }
        return group;
    }

    private static Node node(PageItem item, WritableImage design) {
        return switch (item) {
            case PageItem.Line line -> {
                Line node = new Line(line.x1(), line.y1(), line.x2(), line.y2());
                node.setStroke(color(line.rgb()));
                node.setStrokeWidth(line.width());
                node.setStrokeLineCap(StrokeLineCap.BUTT);
                if (line.dashed()) {
                    node.getStrokeDashArray().setAll(4.0, 3.0);
                }
                yield node;
            }
            case PageItem.Swatch swatch -> {
                Rectangle node = new Rectangle(swatch.x(), swatch.y(), swatch.size(), swatch.size());
                node.setFill(color(swatch.rgb()));
                node.setStroke(Color.BLACK);
                node.setStrokeWidth(0.5);
                yield node;
            }
            case PageItem.Arrow arrow -> {
                Polygon node = new Polygon(arrow.x(), arrow.y(), arrow.x() + arrow.size() / 2,
                        arrow.y() + arrow.size(), arrow.x() - arrow.size() / 2, arrow.y() + arrow.size());
                node.setFill(Color.BLACK);
                node.setStroke(null);
                yield node;
            }
            case PageItem.Text text -> {
                Text node = new Text(text.x(), text.baseline(), text.text());
                node.setFont(font(text.size(), text.bold()));
                node.setFill(Color.BLACK);
                node.setStroke(null);
                yield node;
            }
            case PageItem.Design placed -> {
                // The view keeps the size of the picture, and a transform scales it. JavaFX 25 cuts the place of a
                // picture to whole units when it prints, which would change a size given to the view.
                ImageView node = new ImageView(design);
                node.getTransforms().addAll(new Translate(placed.x(), placed.y()),
                        new Scale(placed.pointsPerPixel(), placed.pointsPerPixel()));
                yield node;
            }
        };
    }

    private static Color color(int rgb) {
        return Color.rgb(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF);
    }

    private static Font font(double size, boolean bold) {
        return Font.font(FONT, bold ? FontWeight.BOLD : FontWeight.NORMAL, size);
    }
}
