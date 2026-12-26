// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.cbartram.stitchwren.core.ThreadColor;
import java.nio.charset.Charset;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ThreadCsvTest {
    private static final ThreadColor RED = new ThreadColor(0xED171F, "Red", "", "1902");
    private static final ThreadColor BLUE = new ThreadColor(0x0A55A3, "Blue", "", "7");

    private static ThreadCsv.Imported read(String text) throws ThreadListException {
        return ThreadCsv.read(text.getBytes(UTF_8));
    }

    private static List<String> problems(byte[] bytes) {
        return catchThrowableOfType(ThreadListException.class, () -> ThreadCsv.read(bytes)).problems();
    }

    private static List<String> problems(String text) {
        return problems(text.getBytes(UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Red,1902,#ED171F\nBlue,7,0a55a3\n",
        "name,number,color\r\nRed,1902,ED171F\r\nBlue,7,#0A55A3\r\n",
        "Color;Code;Name\n#ED171F;1902;Red\n#0A55A3;7;Blue",
        "Name\tNumber\tHex\nRed\t1902\tED171F\nBlue\t7\t0A55A3\n",
        "\"Red\",\"1902\",\"#ED171F\"\r\"Blue\",\"7\",\"#0A55A3\"\r",
        "sep=;\r\nRed;1902;#ED171F\r\nBlue;7;#0A55A3\r\n",
        "Red,1902,#ED171F,,\n,,,,\n\nBlue,7,#0A55A3,,\n",
        "Brand,Name,Number,Colour\nx,Red,1902,#ED171F\ny,Blue,7,#0A55A3\n"
    })
    void readsTheFormsThatSpreadsheetsSave(String text) throws Exception {
        assertThat(read(text).threads()).containsExactly(RED, BLUE);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Name,Color Code,Hex\nRed,1902,#ED171F",
        "Number,Color,Hex,Name\n1902,Crimson,#ED171F,Red",
        "name,number,color code\nRed,1902,#ED171F",
        "name,color code,color\nRed,1902,#ED171F"
    })
    void findsTheColorAmongColumnsWithSimilarNames(String text) throws Exception {
        assertThat(read(text).threads()).containsExactly(RED);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Color,Number,Hex\nRed,1902,#ED171F",
        "Colour,Number,Hex\nRed,1902,#ED171F",
        "Number,Color,Hex\n1902,Red,#ED171F",
        "Table 1\nName,Number,Color\nRed,1902,#ED171F",
        "My threads;;\nName;Number;Color\nRed;1902;#ED171F",
        "\"Threads, 2026\"\r\nName\tNumber\tColor\r\nRed\t1902\t#ED171F"
    })
    void readsColorNamesAsNamesAndATitleAboveTheHeader(String text) throws Exception {
        assertThat(read(text).threads()).containsExactly(RED);
    }

    @Test
    void onlyOneTitleLineAboveAHeaderIsLeftOut() {
        assertThat(problems("Table 1\nMore\nname,number,color\nRed,1,#000000")).first().asString()
                .startsWith("Line 1 ");
        assertThat(problems("Red\nBlue,7,#0A55A3")).first().asString().startsWith("Line 1 has 1 value");
    }

    @Test
    void aQuoteInsideANameDoesNotHideTheSeparator() throws Exception {
        assertThat(read("3\" red;1902;#ED171F").threads()).extracting(ThreadColor::name).containsExactly("3\" red");
    }

    @Test
    @Timeout(5)
    void manyQuotesAreReadQuickly() {
        assertThat(problems(" ".repeat(500_000) + "a" + "\"".repeat(500_000))).isNotEmpty();
    }

    @Test
    void keepsSeparatorsQuotesAndLineBreaksInsideQuotes() throws Exception {
        assertThat(read("\"Red, \"\"bright\"\"; deep\",1,#ED171F\n\"Two\nlines\",2,#000000\n12\" spool,3,#000000")
                .threads()).extracting(ThreadColor::name)
                .containsExactly("Red, \"bright\"; deep", "Two lines", "12\" spool");
    }

    @Test
    void readsTheCharacterSetsOfWindowsAndTheMac() throws Exception {
        String line = "Gr\u00FCn \u00E9t\u00E9,1,#00FF00";
        List<byte[]> files = List.of(
                line.getBytes(UTF_8),
                ("\uFEFF" + line).getBytes(UTF_8),
                ("\uFEFF" + line).getBytes(UTF_16LE),
                (line + "\r\n").getBytes(Charset.forName("windows-1252")),
                // "CSV (Macintosh)" from Excel: Mac Roman with a carriage return at the end of each line.
                new byte[] {'G', 'r', (byte) 0x9F, 'n', ' ', (byte) 0x8E, 't', (byte) 0x8E, ',', '1', ',', '#', '0',
                    '0', 'F', 'F', '0', '0', '\r'});

        for (byte[] file : files) {
            assertThat(ThreadCsv.read(file).threads()).extracting(ThreadColor::name)
                    .containsExactly("Gr\u00FCn \u00E9t\u00E9");
        }
    }

    @Test
    void aThreadMayLackANameOrANumber() throws Exception {
        assertThat(read(",1902,#ED171F\nBlue,,#0A55A3").threads()).containsExactly(
                new ThreadColor(0xED171F, "1902", "", "1902"), new ThreadColor(0x0A55A3, "Blue", "", ""));
    }

    @Test
    void aRepeatedLineCountsOnceAndIsSaid() throws Exception {
        ThreadCsv.Imported imported = read("Red,1902,#ED171F\nBlue,7,#0A55A3\nRed,1902,ed171f\n");

        assertThat(imported.threads()).containsExactly(RED, BLUE);
        assertThat(imported.notes()).containsExactly("Line 3 repeats line 1, so it counts once.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "a,1,#FFFFFF\\nRed,2,reddish|Line 2 has a color that can't be read",
        "a,1,#FFFFFF\\n\\nRed,2|Line 3 has 2 values",
        "a,1,#FFFFFF,extra|Line 1 has 4 values",
        "Black,0,000|Line 1 has a color",
        "name,number,color\\nRed,2,|Line 2 has no color",
        "name,number,color\\n,,#000000|Line 2 has neither a name nor a number",
        "name,number\\nRed,2|Line 1 names the columns, but none is called color",
        "number only,color\\nRed,#000000|Line 1 names the columns, but none is called name or number",
        "a,1,#FFFFFF\\n\"b,2,#000000|Line 2 opens a quote",
        "name,number,color|The file has a header line but no threads."
    })
    void saysWhatIsWrongAndWhere(String text, String problem) {
        assertThat(problems(text.replace("\\n", "\n"))).first().asString().startsWith(problem);
    }

    @Test
    void listsSeveralProblemsAndCountsTheRest() {
        assertThat(problems("x\n".repeat(20))).hasSize(9).last().isEqualTo("There are problems on 12 more lines.");
    }

    @Test
    void refusesWhatIsNoThreadList() {
        assertThat(problems("")).containsExactly("The file is empty.");
        assertThat(problems("\uFEFF\r\n,,\r\n")).containsExactly("The file is empty.");
        assertThat(problems(new byte[] {'P', 'K', 3, 4, 0})).first().asString().startsWith("This is a spreadsheet");
        assertThat(problems(new byte[] {1, 0, 2})).containsExactly("This file isn't text. Choose a CSV file.");
        assertThat(problems(new byte[ThreadCsv.MAX_FILE_SIZE + 1])).first().asString().contains("too large");
        assertThat(problems("x".repeat(101) + ",1,#000000")).first().asString().contains("longer than 100");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i <= 5000; i++) {
            many.append("a,").append(i).append(",#000000\n");
        }
        assertThat(problems(many.toString())).containsExactly("The file has more than 5000 threads.");
    }

    @Property
    void anyBytesEndInAListOrAProblem(@ForAll byte[] bytes) {
        try {
            assertThat(ThreadCsv.read(bytes).threads()).isNotEmpty();
        } catch (ThreadListException e) {
            assertThat(e.problems()).isNotEmpty();
        }
    }

    @Property
    void anyTextEndsInAListOrAProblem(@ForAll String text) {
        anyBytesEndInAListOrAProblem(("sep=" + text).getBytes(UTF_8));
        anyBytesEndInAListOrAProblem(text.getBytes(UTF_8));
    }
}
