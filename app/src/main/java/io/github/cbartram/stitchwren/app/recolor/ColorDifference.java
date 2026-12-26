// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * How different two colors look, as CIEDE2000. The formula follows G. Sharma, W. Wu and E. N. Dalal, "The CIEDE2000
 * Color-Difference Formula: Implementation Notes, Supplementary Test Data, and Mathematical Observations", Color
 * Research and Application 30(1), 2005. Colors are read as sRGB (IEC 61966-2-1) under D65 light.
 *
 * <p>About 1 is the smallest difference that can be seen side by side.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ColorDifference {
    /** From here on two colors are clearly not the same, also when they are not side by side. */
    private static final double CLEAR = 10;

    private static final double POW_25_7 = Math.pow(25, 7);

    /** The difference of two colors, each as 0xRRGGBB. */
    public static double between(int first, int second) {
        return between(lab(first), lab(second));
    }

    /** Whether the machine's screen shows something clearly else than the chosen color. */
    public static boolean clearly(int chosen, int shown) {
        return between(chosen, shown) >= CLEAR;
    }

    /** The difference of two CIELAB colors, each as lightness, a and b. */
    static double between(double[] first, double[] second) {
        double chroma = (Math.hypot(first[1], first[2]) + Math.hypot(second[1], second[2])) / 2;
        double g = 0.5 * (1 - Math.sqrt(Math.pow(chroma, 7) / (Math.pow(chroma, 7) + POW_25_7)));
        double a1 = (1 + g) * first[1];
        double a2 = (1 + g) * second[1];
        double c1 = Math.hypot(a1, first[2]);
        double c2 = Math.hypot(a2, second[2]);
        double h1 = hue(first[2], a1);
        double h2 = hue(second[2], a2);
        double deltaLightness = second[0] - first[0];
        double deltaChroma = c2 - c1;
        double turn = 0;
        double meanHue = h1 + h2;
        if (c1 * c2 != 0) {
            turn = h2 - h1;
            if (turn > 180) {
                turn -= 360;
            } else if (turn < -180) {
                turn += 360;
            }
            if (Math.abs(h1 - h2) > 180) {
                meanHue += meanHue < 360 ? 360 : -360;
            }
            meanHue /= 2;
        }
        double deltaHue = 2 * Math.sqrt(c1 * c2) * sin(turn / 2);
        double lightness = (first[0] + second[0]) / 2;
        double meanChroma = (c1 + c2) / 2;
        double t = 1 - 0.17 * cos(meanHue - 30) + 0.24 * cos(2 * meanHue) + 0.32 * cos(3 * meanHue + 6)
                - 0.20 * cos(4 * meanHue - 63);
        double fromMiddle = (lightness - 50) * (lightness - 50);
        double sl = 1 + 0.015 * fromMiddle / Math.sqrt(20 + fromMiddle);
        double sc = 1 + 0.045 * meanChroma;
        double sh = 1 + 0.015 * meanChroma * t;
        double blue = (meanHue - 275) / 25;
        double rc = 2 * Math.sqrt(Math.pow(meanChroma, 7) / (Math.pow(meanChroma, 7) + POW_25_7));
        double rt = -sin(60 * Math.exp(-blue * blue)) * rc;
        double l = deltaLightness / sl;
        double c = deltaChroma / sc;
        double h = deltaHue / sh;
        return Math.sqrt(l * l + c * c + h * h + rt * c * h);
    }

    static double[] lab(int rgb) {
        double r = linear(rgb >> 16 & 0xFF);
        double g = linear(rgb >> 8 & 0xFF);
        double b = linear(rgb & 0xFF);
        double x = cube((0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047);
        double y = cube(0.2126729 * r + 0.7151522 * g + 0.0721750 * b);
        double z = cube((0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883);
        return new double[] {116 * y - 16, 500 * (x - y), 200 * (y - z)};
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static double cube(double value) {
        return value > 216.0 / 24389 ? Math.cbrt(value) : (24389.0 / 27 * value + 16) / 116;
    }

    private static double hue(double b, double a) {
        if (a == 0 && b == 0) {
            return 0;
        }
        double degrees = Math.toDegrees(Math.atan2(b, a));
        return degrees < 0 ? degrees + 360 : degrees;
    }

    private static double sin(double degrees) {
        return Math.sin(Math.toRadians(degrees));
    }

    private static double cos(double degrees) {
        return Math.cos(Math.toRadians(degrees));
    }
}
