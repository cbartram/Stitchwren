// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Draws a stitch plan with Java2D. It needs no display.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PlanRenderer {
    private static final float THREAD_WIDTH_MM = 0.4f;
    private static final Color FIELD_COLOR = new Color(0x9A9A9A);
    private static final Color JUMP_COLOR = new Color(0x808080);

    public static BufferedImage render(StitchPlan plan, RenderOptions options) {
        BufferedImage image = new BufferedImage(options.widthPx(), options.heightPx(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(options.background()));
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.scale(options.pixelsPerMm(), options.pixelsPerMm());
            g.translate(-options.area().minX(), -options.area().minY());
            options.field().ifPresent(field -> drawField(g, field, options.pixelsPerMm()));
            drawStitches(g, plan, options);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void drawField(Graphics2D g, Bounds field, double pixelsPerMm) {
        g.setColor(FIELD_COLOR);
        g.setStroke(new BasicStroke((float) (1 / pixelsPerMm)));
        g.draw(new Rectangle2D.Double(field.minX(), field.minY(), field.width(), field.height()));
        g.draw(new Line2D.Double(-2, 0, 2, 0));
        g.draw(new Line2D.Double(0, -2, 0, 2));
    }

    private static void drawStitches(Graphics2D g, StitchPlan plan, RenderOptions options) {
        BasicStroke thread = new BasicStroke(THREAD_WIDTH_MM, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        BasicStroke loose = new BasicStroke(THREAD_WIDTH_MM / 3, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1,
                new float[] {1, 1}, 0);
        for (StitchBlock block : plan.blocks()) {
            Path2D.Double sewn = new Path2D.Double();
            Path2D.Double jumped = new Path2D.Double();
            Point needle = null;
            boolean carried = false;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (needle != null) {
                            append(carried ? jumped : sewn, needle, to);
                        }
                        needle = to;
                        carried = false;
                    }
                    case Command.Jump _ -> carried = true;
                    case Command.Trim _ -> needle = null;
                }
            }
            if (options.showJumps()) {
                g.setColor(JUMP_COLOR);
                g.setStroke(loose);
                g.draw(jumped);
            }
            g.setColor(new Color(block.thread().rgb()));
            g.setStroke(thread);
            g.draw(sewn);
        }
    }

    private static void append(Path2D.Double path, Point from, Point to) {
        var current = path.getCurrentPoint();
        if (current == null || current.getX() != from.x() || current.getY() != from.y()) {
            path.moveTo(from.x(), from.y());
        }
        path.lineTo(to.x(), to.y());
    }
}
