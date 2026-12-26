// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Reads a list of one's own threads from a CSV file with name, number and color. The file is untrusted, so reading it
 * ends in a list or in a {@link ThreadListException}. A file with a problem imports nothing.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ThreadCsv {
    public static final int MAX_FILE_SIZE = 1024 * 1024;
    private static final int MAX_THREADS = 5000;
    private static final int MAX_NAME = 100;
    private static final int MAX_NUMBER = 40;
    private static final int MAX_PROBLEMS = 8;

    private static final Pattern COLOR = Pattern.compile("#?[0-9A-Fa-f]{6}");
    private static final Set<String> NAMES = Set.of("name", "thread", "thread name", "color name", "colour name",
            "description");
    /** A "color code" is the number on the spool when another column holds the color itself. */
    private static final List<String> NUMBERS = List.of("number", "thread number", "color number", "colour number",
            "no", "no.", "nr", "code", "#", "color code", "colour code");
    /** The surest first, because a column called color may hold the name of the color. */
    private static final List<String> COLORS = List.of("hex", "hex color", "hex colour", "hex code", "rgb", "color",
            "colour", "color code", "colour code");
    /** What a column is called that holds the name of the color, when another one holds the color itself. */
    private static final List<String> COLOR_NAMES = List.of("color", "colour");

    /**
     * @param threads each thread once, in the order of the file
     * @param notes   what was left out, in words for the person at the screen
     */
    public record Imported(List<ThreadColor> threads, List<String> notes) {
        public Imported {
            threads = List.copyOf(threads);
            notes = List.copyOf(notes);
        }
    }

    private record Columns(int name, int number, int color) {
    }

    public static Imported read(byte[] bytes) throws ThreadListException {
        if (bytes.length > MAX_FILE_SIZE) {
            throw new ThreadListException("The file is larger than 1 MB, which is too large for a thread list.");
        }
        List<CsvText.Line> lines = CsvText.lines(CsvText.decode(bytes)).stream()
                .filter(line -> !line.isEmpty())
                .toList();
        if (lines.isEmpty()) {
            throw new ThreadListException("The file is empty.");
        }
        // A spreadsheet program such as Numbers writes the title of the table above it.
        if (lines.size() > 1 && isTitle(lines.getFirst()) && isHeader(lines.get(1))) {
            lines = lines.subList(1, lines.size());
        }
        Columns columns = new Columns(0, 1, 2);
        boolean header = isHeader(lines.getFirst());
        if (header) {
            columns = columns(lines.getFirst());
            lines = lines.subList(1, lines.size());
        }
        Map<ThreadColor, Integer> threads = new HashMap<>();
        List<ThreadColor> ordered = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        int repeats = 0;
        for (CsvText.Line line : lines) {
            try {
                ThreadColor thread = thread(line, columns, header);
                Integer first = threads.putIfAbsent(thread, line.number());
                if (first == null) {
                    ordered.add(thread);
                    if (ordered.size() > MAX_THREADS) {
                        throw new ThreadListException("The file has more than " + MAX_THREADS + " threads.");
                    }
                } else if (++repeats <= MAX_PROBLEMS) {
                    notes.add("Line " + line.number() + " repeats line " + first + ", so it counts once.");
                }
            } catch (IllegalArgumentException e) {
                problems.add("Line " + line.number() + " " + e.getMessage());
            }
        }
        if (repeats > MAX_PROBLEMS) {
            notes.add((repeats - MAX_PROBLEMS) + " more lines repeat an earlier one.");
        }
        if (!problems.isEmpty()) {
            if (problems.size() > MAX_PROBLEMS) {
                int more = problems.size() - MAX_PROBLEMS;
                problems = new ArrayList<>(problems.subList(0, MAX_PROBLEMS));
                problems.add("There are problems on " + more + " more lines.");
            }
            throw new ThreadListException(problems);
        }
        if (ordered.isEmpty()) {
            throw new ThreadListException("The file has a header line but no threads.");
        }
        return new Imported(ordered, notes);
    }

    private static boolean isTitle(CsvText.Line line) {
        List<String> values = line.values().stream().filter(value -> !value.isBlank()).toList();
        return values.size() == 1 && !COLOR.matcher(values.getFirst().strip()).matches();
    }

    private static boolean isHeader(CsvText.Line line) {
        if (line.values().stream().anyMatch(value -> COLOR.matcher(value.strip()).matches())) {
            return false;
        }
        List<String> words = words(line);
        return words.stream().anyMatch(COLORS::contains)
                || words.stream().anyMatch(NAMES::contains) && words.stream().anyMatch(NUMBERS::contains);
    }

    private static Columns columns(CsvText.Line header) throws ThreadListException {
        List<String> words = words(header);
        int name = words.stream().filter(NAMES::contains).findFirst().map(words::indexOf).orElse(-1);
        int color = find(words, COLORS, -1);
        if (name < 0) {
            name = find(words, COLOR_NAMES, color);
        }
        int number = find(words, NUMBERS, color);
        if (color < 0) {
            throw new ThreadListException("Line " + header.number() + " names the columns, but none is called color.");
        }
        if (name < 0 && number < 0) {
            throw new ThreadListException("Line " + header.number()
                    + " names the columns, but none is called name or number.");
        }
        return new Columns(name, number, color);
    }

    private static List<String> words(CsvText.Line line) {
        return line.values().stream().map(value -> value.strip().toLowerCase(Locale.ROOT)).toList();
    }

    /** The column of the first wanted word that the header has, leaving out one column that is used already. */
    private static int find(List<String> words, List<String> wanted, int used) {
        for (String word : wanted) {
            for (int i = 0; i < words.size(); i++) {
                if (i != used && words.get(i).equals(word)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static ThreadColor thread(CsvText.Line line, Columns columns, boolean header) {
        List<String> values = line.values();
        if (!header) {
            // Spreadsheet programs add empty values up to the widest line.
            int count = values.size();
            while (count > 0 && values.get(count - 1).isBlank()) {
                count--;
            }
            if (count != 3) {
                throw new IllegalArgumentException("has " + count + (count == 1 ? " value" : " values")
                        + ". It needs a name, a number and a color.");
            }
        }
        String name = value(values, columns.name(), MAX_NAME, "a name");
        String number = value(values, columns.number(), MAX_NUMBER, "a number");
        String color = columns.color() < values.size() ? values.get(columns.color()).strip() : "";
        if (color.isEmpty()) {
            throw new IllegalArgumentException("has no color.");
        }
        if (!COLOR.matcher(color).matches()) {
            throw new IllegalArgumentException("has a color that can't be read: \"" + shortened(color)
                    + "\". Write six characters, such as #ED171F. A spreadsheet program drops zeros at the start "
                    + "unless the column is formatted as text.");
        }
        if (name.isEmpty() && number.isEmpty()) {
            throw new IllegalArgumentException("has neither a name nor a number.");
        }
        int rgb = Integer.parseInt(color.substring(color.length() - 6), 16);
        return new ThreadColor(rgb, name.isEmpty() ? number : name, "", number);
    }

    private static String value(List<String> values, int column, int longest, String what) {
        String value = column < 0 || column >= values.size() ? "" : values.get(column).strip();
        value = value.replace('\n', ' ').replace('\t', ' ');
        if (value.length() > longest) {
            throw new IllegalArgumentException("has " + what + " longer than " + longest + " characters.");
        }
        if (value.chars().anyMatch(c -> Character.isISOControl(c) || c == 0xFFFD)) {
            throw new IllegalArgumentException("has characters that can't be read. Save the file as CSV UTF-8.");
        }
        return value;
    }

    private static String shortened(String text) {
        String clean = text.replaceAll("\\p{Cntrl}", " ");
        return clean.length() > 20 ? clean.substring(0, 20) + "..." : clean;
    }
}
