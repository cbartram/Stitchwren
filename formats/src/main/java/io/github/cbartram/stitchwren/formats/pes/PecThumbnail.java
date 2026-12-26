// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The black and white pictures a machine shows in its file list, one bit per pixel with the lowest bit on the left.
 *
 * <p>The border around the drawing stays empty. That matters beyond looks: some readers take the end of the
 * stitches to be FF 00, and the 00 is the first byte of the first picture.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class PecThumbnail {
    static final int STRIDE = 6;
    static final int WIDTH = STRIDE * 8;
    static final int HEIGHT = 38;
    static final int SIZE = STRIDE * HEIGHT;
    private static final int BORDER = 3;

    /**
     * @param bounds the bounds of the whole design, so that pictures of single blocks line up with it
     */
    static byte[] draw(List<StitchBlock> blocks, Bounds bounds) {
        byte[] pixels = new byte[SIZE];
        double scale = Math.min((WIDTH - 1 - 2 * BORDER) / Math.max(bounds.width(), 0.1),
                (HEIGHT - 1 - 2 * BORDER) / Math.max(bounds.height(), 0.1));
        Point center = bounds.center();
        for (StitchBlock block : blocks) {
            boolean sewing = false;
            int lastX = 0;
            int lastY = 0;
            for (Command command : block.commands()) {
                if (command instanceof Command.Stitch(Point to)) {
                    int x = (int) Math.round((to.x() - center.x()) * scale + (WIDTH - 1) / 2.0);
                    int y = (int) Math.round((to.y() - center.y()) * scale + (HEIGHT - 1) / 2.0);
                    line(pixels, sewing ? lastX : x, sewing ? lastY : y, x, y);
                    lastX = x;
                    lastY = y;
                    sewing = true;
                } else {
                    sewing = false;
                }
            }
        }
        return pixels;
    }

    private static void line(byte[] pixels, int fromX, int fromY, int toX, int toY) {
        int steps = Math.max(1, Math.max(Math.abs(toX - fromX), Math.abs(toY - fromY)));
        for (int i = 0; i <= steps; i++) {
            int x = fromX + Math.round((toX - fromX) * i / (float) steps);
            int y = fromY + Math.round((toY - fromY) * i / (float) steps);
            pixels[y * STRIDE + x / 8] |= (byte) (1 << x % 8);
        }
    }
}
