// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Turns the bytes of a CSV file into lines of values, in the forms that spreadsheet programs on Windows and a Mac save.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class CsvText {
    /** The upper half of the Mac Roman character set, which not every Java runtime brings along. */
    private static final String MAC_ROMAN =
            "\u00C4\u00C5\u00C7\u00C9\u00D1\u00D6\u00DC\u00E1\u00E0\u00E2\u00E4\u00E3\u00E5\u00E7\u00E9\u00E8"
            + "\u00EA\u00EB\u00ED\u00EC\u00EE\u00EF\u00F1\u00F3\u00F2\u00F4\u00F6\u00F5\u00FA\u00F9\u00FB\u00FC"
            + "\u2020\u00B0\u00A2\u00A3\u00A7\u2022\u00B6\u00DF\u00AE\u00A9\u2122\u00B4\u00A8\u2260\u00C6\u00D8"
            + "\u221E\u00B1\u2264\u2265\u00A5\u00B5\u2202\u2211\u220F\u03C0\u222B\u00AA\u00BA\u03A9\u00E6\u00F8"
            + "\u00BF\u00A1\u00AC\u221A\u0192\u2248\u2206\u00AB\u00BB\u2026\u00A0\u00C0\u00C3\u00D5\u0152\u0153"
            + "\u2013\u2014\u201C\u201D\u2018\u2019\u00F7\u25CA\u00FF\u0178\u2044\u20AC\u2039\u203A\uFB01\uFB02"
            + "\u2021\u00B7\u201A\u201E\u2030\u00C2\u00CA\u00C1\u00CB\u00C8\u00CD\u00CE\u00CF\u00CC\u00D3\u00D4"
            + "\uF8FF\u00D2\u00DA\u00DB\u00D9\u0131\u02C6\u02DC\u00AF\u02D8\u02D9\u02DA\u00B8\u02DD\u02DB\u02C7";

    /**
     * One line of the table. A value in quotes can span several lines of the file.
     *
     * @param number the line of the file where it starts, counted from 1
     */
    record Line(int number, List<String> values) {
        boolean isEmpty() {
            return values.stream().allMatch(String::isBlank);
        }
    }

    /**
     * Reads UTF-8 and UTF-16 by their marks, and UTF-8 without one. Anything else comes from an older spreadsheet
     * format: Mac Roman when the lines end as on an old Mac, and the Windows character set otherwise.
     */
    static String decode(byte[] bytes) throws ThreadListException {
        if (starts(bytes, 0xEF, 0xBB, 0xBF)) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        if (starts(bytes, 0xFF, 0xFE)) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (starts(bytes, 0xFE, 0xFF)) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        if (starts(bytes, 'P', 'K', 3, 4) || starts(bytes, 0xD0, 0xCF, 0x11, 0xE0)) {
            throw new ThreadListException("This is a spreadsheet file, not a CSV file. "
                    + "Open it in your spreadsheet program and save it as CSV.");
        }
        boolean lineFeed = false;
        boolean carriageReturn = false;
        for (byte value : bytes) {
            if (value == 0) {
                throw new ThreadListException("This file isn't text. Choose a CSV file.");
            }
            lineFeed |= value == '\n';
            carriageReturn |= value == '\r';
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return carriageReturn && !lineFeed ? macRoman(bytes)
                    : new String(bytes, Charset.forName("windows-1252"));
        }
    }

    /** Splits text into lines and values, with the separator that the first line uses. */
    static List<Line> lines(String text) throws ThreadListException {
        char separator = ',';
        int start = 0;
        int firstNumber = 1;
        // Excel reads a first line such as "sep=;" as the separator, and so do we.
        if (text.regionMatches(true, 0, "sep=", 0, 4) && text.length() > 4) {
            separator = text.charAt(4);
            int end = 5;
            while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
                end++;
            }
            start = text.startsWith("\r\n", end) ? end + 2 : Math.min(end + 1, text.length());
            firstNumber = 2;
        } else {
            separator = separator(text);
        }
        List<Line> lines = new ArrayList<>();
        List<String> values = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        // Whether the value has more than spaces, kept here so that a quote never costs a look through the value.
        boolean written = false;
        int number = firstNumber;
        int lineStart = firstNumber;
        int quoteStart = 0;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean lineEnd = c == '\n' || c == '\r';
            if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                i++;
            }
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    value.append('"');
                    written = true;
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    value.append(lineEnd ? '\n' : c);
                    written |= !Character.isWhitespace(c);
                    number += lineEnd ? 1 : 0;
                }
            } else if (c == '"' && !written) {
                value.setLength(0);
                quoted = true;
                quoteStart = number;
            } else if (c == separator) {
                values.add(value.toString());
                value.setLength(0);
                written = false;
            } else if (lineEnd) {
                values.add(value.toString());
                value.setLength(0);
                written = false;
                lines.add(new Line(lineStart, List.copyOf(values)));
                values.clear();
                number++;
                lineStart = number;
            } else {
                value.append(c);
                written |= !Character.isWhitespace(c);
            }
        }
        if (quoted) {
            throw new ThreadListException("Line " + quoteStart + " opens a quote that never closes.");
        }
        if (!value.isEmpty() || !values.isEmpty()) {
            values.add(value.toString());
            lines.add(new Line(lineStart, List.copyOf(values)));
        }
        return lines;
    }

    /** The one of semicolon, tab and comma that the first line with any of them has most often outside quotes. */
    private static char separator(String text) {
        int semicolons = 0;
        int tabs = 0;
        int commas = 0;
        boolean quoted = false;
        // A quote only opens a quoted value at its start. Anywhere else it is a mark such as the one for inches.
        boolean atStart = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    i++;
                } else {
                    quoted = c != '"';
                }
            } else if (c == '\n' || c == '\r') {
                // A title line has no separator, so the line below it decides.
                if (semicolons + tabs + commas > 0) {
                    break;
                }
                atStart = true;
            } else if (c == ';' || c == '\t' || c == ',') {
                semicolons += c == ';' ? 1 : 0;
                tabs += c == '\t' ? 1 : 0;
                commas += c == ',' ? 1 : 0;
                atStart = true;
            } else if (!Character.isWhitespace(c)) {
                quoted = c == '"' && atStart;
                atStart = false;
            }
        }
        if (semicolons > 0 && semicolons >= tabs && semicolons >= commas) {
            return ';';
        }
        return tabs > 0 && tabs >= commas ? '\t' : ',';
    }

    private static String macRoman(byte[] bytes) {
        StringBuilder text = new StringBuilder(bytes.length);
        for (byte value : bytes) {
            text.append(value >= 0 ? (char) value : MAC_ROMAN.charAt(value + 128));
        }
        return text.toString();
    }

    private static boolean starts(byte[] bytes, int... mark) {
        if (bytes.length < mark.length) {
            return false;
        }
        for (int i = 0; i < mark.length; i++) {
            if ((bytes[i] & 0xFF) != mark[i]) {
                return false;
            }
        }
        return true;
    }
}
