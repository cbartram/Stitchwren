// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

/**
 * A block of pixels to draw strokes into. The color of a pixel depends only on its position on the shared grid and on
 * the strokes, never on the block it is drawn in, and it is the same on every computer.
 *
 * <p>Strokes are drawn from the top one to the bottom one. Where they only partly cover a pixel, their shares add up
 * until the pixel is full, and everything below a full pixel is skipped. Threads that lie side by side therefore don't
 * let the fabric shine through, and a dense design costs little more than what can be seen of it.
 */
final class StrokeRaster {
    /** Where the light comes from: the upper left. */
    private static final double LIGHT_X = -0.6;
    private static final double LIGHT_Y = -0.8;

    /** How bright a thread is at its edge. In a dense satin, little more than the edges can be seen. */
    private static final double EDGE = 0.66;
    /** What the middle of a thread gets on top of that. */
    private static final double ROUND = 0.44;
    /** What the side that faces the light gets, and the other side loses. */
    private static final double SIDE = 0.08;
    /** What the end that faces the light gets, and the other end loses. It makes a satin look raised. */
    private static final double TILT = 0.22;
    /** What both ends lose where they go into the fabric. It sets the stitches of a fill apart. */
    private static final double DIVE = 0.12;
    private static final double BRIGHTEST = EDGE + ROUND + SIDE + TILT;
    /** From this brightness on, a thread starts to shine white. */
    private static final double SHINE_FROM = 0.95;
    private static final double SHINE = 0.9;
    private static final int LIGHT_STEPS = 256;

    private final int width;
    private final int height;
    private final double originX;
    private final double originY;
    /** Premultiplied with the share of the pixel that is covered, which is in the top byte. */
    private final int[] pixels;
    /** The colors of the last thread from dark to bright. */
    private final int[] lit = new int[LIGHT_STEPS + 1];
    private int litRgb = -1;

    /** Makes an empty block whose upper left corner is at the given place on the grid. */
    StrokeRaster(double originX, double originY, int width, int height) {
        this.originX = originX;
        this.originY = originY;
        this.width = width;
        this.height = height;
        this.pixels = new int[width * height];
    }

    /** Draws a line in a single color, below everything that is there. */
    void flat(double fromX, double fromY, double toX, double toY, double radius, int rgb) {
        stroke(fromX, fromY, toX, toY, radius, rgb, false, false, toX, toY, 0);
    }

    /**
     * Draws one piece of a longer line in a single color. Where two pieces meet, only one of them fills a pixel, so a
     * line is equally wide no matter how short its pieces are.
     *
     * @param joined whether another piece ends where this one starts
     * @param nextX  where the next piece ends. The end of this piece when there is no next one
     */
    void flatPiece(double fromX, double fromY, double toX, double toY, double radius, int rgb, boolean joined,
                   double nextX, double nextY) {
        stroke(fromX, fromY, toX, toY, radius, rgb, false, joined, nextX, nextY, 0);
    }

    /** Draws a line of dashes that are as long as the gaps between them. */
    void dashed(double fromX, double fromY, double toX, double toY, double radius, int rgb, double dash) {
        stroke(fromX, fromY, toX, toY, radius, rgb, false, false, toX, toY, dash);
    }

    /** Draws a stitch as a round thread that comes out of the fabric at one end and goes back in at the other. */
    void thread(double fromX, double fromY, double toX, double toY, double radius, int rgb) {
        light(rgb);
        stroke(fromX, fromY, toX, toY, radius, rgb, true, false, toX, toY, 0);
    }

    private void stroke(double fromX, double fromY, double toX, double toY, double radius, int rgb, boolean shaded,
                        boolean joined, double nextX, double nextY, double dash) {
        double reach = radius + 0.5;
        double boxLeft = Math.min(fromX, toX) - reach;
        double boxRight = Math.max(fromX, toX) + reach;
        int top = firstPixel(Math.min(fromY, toY) - reach - originY);
        int bottom = lastPixel(Math.max(fromY, toY) + reach - originY, height);
        if (top > bottom || boxRight < originX || boxLeft > originX + width) {
            return;
        }
        double dx = toX - fromX;
        double dy = toY - fromY;
        double length = Math.sqrt(dx * dx + dy * dy);
        double alongX = length > 0 ? dx / length : 1;
        double alongY = length > 0 ? dy / length : 0;
        double nextLength = Math.sqrt((nextX - toX) * (nextX - toX) + (nextY - toY) * (nextY - toY));
        double nextAlongX = nextLength > 0 ? (nextX - toX) / nextLength : 0;
        double nextAlongY = nextLength > 0 ? (nextY - toY) / nextLength : 0;
        double toPlace = length > 0 ? 2 / length : 0;
        double tilt = length > 0 ? TILT * (alongX * LIGHT_X + alongY * LIGHT_Y) : 0;
        double side = SIDE * (alongX * LIGHT_Y - alongY * LIGHT_X) / radius;
        // A line that is thinner than a pixel can't cover all of it.
        double fullCoverage = Math.min(1, 2 * radius);

        for (int row = top; row <= bottom; row++) {
            double y = originY + row + 0.5 - fromY;
            double left = boxLeft;
            double right = boxRight;
            if (Math.abs(alongY) > 1e-3) {
                double middle = fromX + y * alongX / alongY;
                double half = reach / Math.abs(alongY);
                left = Math.max(left, middle - half);
                right = Math.min(right, middle + half);
            }
            int end = lastPixel(right - originX, width);
            for (int column = firstPixel(left - originX); column <= end; column++) {
                int index = row * width + column;
                if (pixels[index] >>> 24 == 255) {
                    continue;
                }
                double x = originX + column + 0.5 - fromX;
                double along = x * alongX + y * alongY;
                double across = y * alongX - x * alongY;
                double distance = Math.abs(across);
                if (along <= 0) {
                    if (joined) {
                        continue;
                    }
                    distance = Math.sqrt(across * across + along * along);
                } else if (along > length - 1e-6) {
                    // The same math as for "along" in the next piece, so that no pixel is left out by both.
                    double nextAlong = (originX + column + 0.5 - toX) * nextAlongX
                            + (originY + row + 0.5 - toY) * nextAlongY;
                    if (nextAlong > 0) {
                        continue;
                    }
                    double beyond = Math.max(0, along - length);
                    distance = Math.sqrt(across * across + beyond * beyond);
                }
                double coverage = reach - distance;
                if (coverage <= 0) {
                    continue;
                }
                if (coverage > fullCoverage) {
                    coverage = fullCoverage;
                }
                if (dash > 0) {
                    coverage *= dashCoverage(along, dash);
                }
                int color = rgb;
                if (shaded) {
                    double out = distance / radius;
                    double round = out < 1 ? Math.sqrt(1 - out * out) : 0;
                    double place = along <= 0 ? -1 : along >= length ? 1 : along * toPlace - 1;
                    double dive = place * place * place * place;
                    double light = EDGE + ROUND * round + side * across + tilt * place - DIVE * dive;
                    color = lit[Math.clamp((int) (light * (LIGHT_STEPS / BRIGHTEST)), 0, LIGHT_STEPS)];
                }
                addBelow(index, color, (int) (coverage * 255 + 0.5));
            }
        }
    }

    /** The first pixel whose middle isn't before a position. The tiny margin makes up for rounding. */
    private static int firstPixel(double position) {
        return (int) Math.max(0, Math.ceil(position - 0.5 - 1e-6));
    }

    private static int lastPixel(double position, int size) {
        return (int) Math.min(size - 1, Math.floor(position - 0.5 + 1e-6));
    }

    /** How much of a pixel lies on a dash. */
    private static double dashCoverage(double along, double dash) {
        double phase = along - 2 * dash * Math.floor(along / (2 * dash));
        double first = Math.min(phase + 0.5, dash) - Math.max(phase - 0.5, 0);
        double next = phase + 0.5 - 2 * dash;
        return Math.clamp(Math.max(0, first) + Math.max(0, next), 0.0, 1.0);
    }

    /** Mixes the colors of a thread from dark to bright, unless they are there already. */
    private void light(int rgb) {
        if (rgb == litRgb) {
            return;
        }
        litRgb = rgb;
        for (int i = 0; i <= LIGHT_STEPS; i++) {
            double light = i * BRIGHTEST / LIGHT_STEPS;
            double shine = Math.max(0, light - SHINE_FROM) * SHINE;
            double body = Math.min(1, light) * (1 - shine);
            int red = (int) ((rgb >> 16 & 0xFF) * body + 255 * shine + 0.5);
            int green = (int) ((rgb >> 8 & 0xFF) * body + 255 * shine + 0.5);
            int blue = (int) ((rgb & 0xFF) * body + 255 * shine + 0.5);
            lit[i] = red << 16 | green << 8 | blue;
        }
    }

    /** Fills the free part of a pixel, at most as much as the stroke covers. */
    private void addBelow(int index, int rgb, int share) {
        if (pixels[index] == 0 && share == 255) {
            pixels[index] = 0xFF000000 | rgb;
            return;
        }
        int above = pixels[index];
        int covered = above >>> 24;
        int added = Math.min(share, 255 - covered);
        int red = mix(above >> 16 & 0xFF, rgb >> 16 & 0xFF, added);
        int green = mix(above >> 8 & 0xFF, rgb >> 8 & 0xFF, added);
        int blue = mix(above & 0xFF, rgb & 0xFF, added);
        pixels[index] = covered + added << 24 | red << 16 | green << 8 | blue;
    }

    private static int mix(int above, int color, int added) {
        return Math.min(255, above + (color * added + 127) / 255);
    }

    /** What is drawn so far, as {@link #below} takes it. The array is the one of the block. */
    int[] pixels() {
        return pixels;
    }

    /** Puts what another block of this size holds below everything that is there, all of it at once. */
    void below(int[] lower) {
        for (int i = 0; i < pixels.length; i++) {
            int under = lower[i];
            int above = pixels[i];
            int covered = above >>> 24;
            if (under == 0 || covered == 255) {
                continue;
            }
            if (covered == 0) {
                pixels[i] = under;
                continue;
            }
            int share = under >>> 24;
            int added = Math.min(share, 255 - covered);
            int red = Math.min(255, (above >> 16 & 0xFF) + ((under >> 16 & 0xFF) * added + share / 2) / share);
            int green = Math.min(255, (above >> 8 & 0xFF) + ((under >> 8 & 0xFF) * added + share / 2) / share);
            int blue = Math.min(255, (above & 0xFF) + ((under & 0xFF) * added + share / 2) / share);
            pixels[i] = covered + added << 24 | red << 16 | green << 8 | blue;
        }
    }

    /**
     * Copies the block into a picture, on top of the background.
     *
     * @param samples how many pixels of the block, in both directions, become one pixel of the picture
     */
    void copyTo(int[] picture, int offset, int stride, int samples, int background) {
        int full = 255 * samples * samples;
        for (int y = 0; y < height / samples; y++) {
            for (int x = 0; x < width / samples; x++) {
                int covered = 0;
                int red = 0;
                int green = 0;
                int blue = 0;
                for (int row = y * samples; row < (y + 1) * samples; row++) {
                    for (int i = row * width + x * samples; i < row * width + (x + 1) * samples; i++) {
                        int pixel = pixels[i];
                        covered += pixel >>> 24;
                        red += pixel >> 16 & 0xFF;
                        green += pixel >> 8 & 0xFF;
                        blue += pixel & 0xFF;
                    }
                }
                picture[offset + y * stride + x] = 0xFF000000
                        | over(red, background >> 16 & 0xFF, covered, full) << 16
                        | over(green, background >> 8 & 0xFF, covered, full) << 8
                        | over(blue, background & 0xFF, covered, full);
            }
        }
    }

    private static int over(int sum, int background, int covered, int full) {
        return (sum * 255 + background * (full - covered) + full / 2) / full;
    }
}
