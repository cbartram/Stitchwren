// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import static io.github.cbartram.stitchwren.formats.pes.Plans.BLUE;
import static io.github.cbartram.stitchwren.formats.pes.Plans.RED;
import static io.github.cbartram.stitchwren.formats.pes.Plans.block;
import static io.github.cbartram.stitchwren.formats.pes.Plans.jump;
import static io.github.cbartram.stitchwren.formats.pes.Plans.plan;
import static io.github.cbartram.stitchwren.formats.pes.Plans.stitch;
import static io.github.cbartram.stitchwren.formats.pes.Plans.trim;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class PesCodecTest {
    private static final PesCodec CODEC = new PesCodec();
    private static final int PEC = 22;
    private static final StitchPlan SMALL = plan(
            block(RED, jump(-5, -4), stitch(-5, -4), stitch(5, -4), trim(), jump(0, 0), stitch(0, 0), stitch(1, 0)),
            block(BLUE, jump(5, 4), stitch(5, 4), stitch(-5, 4)));

    @Test
    void writesTheDocumentedLayout() throws Exception {
        byte[] file = write(SMALL, "Emma");
        ByteBuffer data = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);

        assertThat(ascii(file, 0, 8)).isEqualTo("#PES0001");
        assertThat(data.getInt(8)).isEqualTo(PEC);
        assertThat(Arrays.copyOfRange(file, 12, PEC)).containsOnly(0);
        assertThat(ascii(file, PEC, 20)).isEqualTo("LA:Emma            \r");
        assertThat(ascii(file, PEC + 20, 12)).isBlank();
        assertThat(hex(file, PEC + 32, 4)).isEqualTo("ff000626");
        assertThat(ascii(file, PEC + 36, 12)).isBlank();
        assertThat(hex(file, PEC + 48, 3)).isEqualTo("010502");
        assertThat(ascii(file, PEC + 51, 461)).isBlank();
        int length = data.getInt(PEC + 514) & 0xFFFFFF;
        assertThat(hex(file, PEC + 512, 2)).isEqualTo("0000");
        assertThat(hex(file, PEC + 517, 3)).isEqualTo("31fff0");
        assertThat(data.getShort(PEC + 520)).isEqualTo((short) 100);
        assertThat(data.getShort(PEC + 522)).isEqualTo((short) 80);
        assertThat(hex(file, PEC + 524, 4)).isEqualTo("e001b001");
        assertThat(hex(file, PEC + 528, length - 16)).isEqualTo(String.join("",
                "9fce9fd8", "0000", "806400", "afcea028", "0000", "0a00",
                "feb002", "90289028", "0000", "8f9c00", "ff"));
        assertThat(file).hasSize(PEC + 512 + length + 3 * PecThumbnail.SIZE);
    }

    @Test
    void thumbnailsShowTheDesignAndThenEachBlock() throws Exception {
        byte[] file = write(SMALL, "Emma");
        int first = file.length - 3 * PecThumbnail.SIZE;
        byte[] whole = Arrays.copyOfRange(file, first, first + PecThumbnail.SIZE);
        byte[] red = Arrays.copyOfRange(file, first + PecThumbnail.SIZE, first + 2 * PecThumbnail.SIZE);
        byte[] blue = Arrays.copyOfRange(file, first + 2 * PecThumbnail.SIZE, file.length);

        for (int i = 0; i < whole.length; i++) {
            assertThat(whole[i]).isEqualTo((byte) (red[i] | blue[i]));
        }
        assertThat(inkRows(red)).startsWith(3).doesNotContain(34);
        assertThat(inkRows(blue)).containsExactly(34);
    }

    /** Some readers, pyembroidery among them, stop only at FF 00, and the 00 comes from the first thumbnail. */
    @Test
    void endMarkerIsFollowedByAZeroByte() throws Exception {
        byte[] file = write(SMALL, "Emma");
        int length = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).getInt(PEC + 514) & 0xFFFFFF;

        assertThat(hex(file, PEC + 512 + length - 1, 2)).isEqualTo("ff00");
    }

    @ParameterizedTest
    @EnumSource(PesForm.class)
    void bothFormsReadBackTheSame(PesForm form) throws Exception {
        DecodedDesign design = read(new PesCodec(form).write(SMALL, new WriteOptions("Emma")));

        assertThat(design.plan()).isEqualTo(SMALL);
        assertThat(design.name()).isEqualTo("Emma");
        assertThat(design.warnings()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"62, 3e", "63, 803f", "64, 8040", "-1, 7f", "-63, 41", "-64, 8fc0", "-65, 8fbf", "1000, 83e8",
            "2047, 87ff", "-2047, 8801"})
    void switchesToTheLongFormInTime(int units, String expected) throws Exception {
        byte[] file = write(plan(block(RED, stitch(0, 0), stitch(units / 10.0, 0))), "");

        assertThat(hex(file, PEC + 530, expected.length() / 2 + 2)).isEqualTo(expected + "00ff");
        assertThat(read(file).plan().blocks().getFirst().commands().getLast()).isEqualTo(stitch(units / 10.0, 0));
    }

    @Test
    void readsTheShortFormExtremesThatItDoesNotWrite() throws Exception {
        assertThat(readStitches("403f" + "3f40").commands()).containsExactly(stitch(-6.4, 6.3), stitch(-0.1, -0.1));
    }

    @Test
    void roundingErrorsDoNotAddUp() throws Exception {
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i <= 1000; i++) {
            commands.add(stitch(i * 0.0449, i * -0.0349));
        }

        DecodedDesign design = read(write(plan(new StitchBlock(RED, commands)), ""));

        assertThat(design.plan().blocks().getFirst().commands().getLast()).isEqualTo(stitch(44.9, -34.9));
    }

    @Test
    void splitsMovesThatAreTooLongForOneEntry() throws Exception {
        StitchPlan plan = plan(block(RED, stitch(-300, 0), trim(), jump(300, 10), stitch(300, 10), stitch(0, 0)));

        List<Command> commands = read(write(plan, "")).plan().blocks().getFirst().commands();

        assertThat(commands).filteredOn(Command.Trim.class::isInstance).hasSize(1);
        assertThat(commands).filteredOn(Command.Jump.class::isInstance).hasSize(3).last().isEqualTo(jump(300, 10));
        assertThat(commands).containsSubsequence(stitch(-300, 0), trim(), jump(300, 10), stitch(300, 10),
                stitch(0, 0));
    }

    @Test
    void differentThreadsStayDifferentAndReturningThreadsStayTheSame() throws Exception {
        ThreadColor nearRed = new ThreadColor(0xEC1820, "Almost red", "", "");
        ThreadColor nearRedToo = new ThreadColor(0xEE1620, "Also almost red", "", "");
        StitchPlan plan = plan(block(nearRed, stitch(0, 0)), block(nearRedToo, stitch(1, 0)),
                block(RED, stitch(2, 0)), block(nearRed, stitch(3, 0)));

        List<ThreadColor> threads = read(write(plan, "")).plan().blocks().stream().map(StitchBlock::thread).toList();

        assertThat(threads.get(2)).as("an exact match keeps its own entry").isEqualTo(RED);
        assertThat(threads.get(3)).isEqualTo(threads.get(0));
        assertThat(threads.subList(0, 3)).doesNotHaveDuplicates();
    }

    @Test
    void uses64ThreadsAtMost() throws Exception {
        List<StitchBlock> blocks = IntStream.rangeClosed(1, 65)
                .mapToObj(i -> block(new ThreadColor(i * 1000, "Thread " + i, "", ""), stitch(i, 0))).toList();

        assertThat(read(write(new StitchPlan(blocks.subList(0, 64)), "")).plan().blocks())
                .extracting(StitchBlock::thread).doesNotHaveDuplicates().hasSize(64);
        assertThatThrownBy(() -> write(new StitchPlan(blocks), ""))
                .isInstanceOf(DesignEncodingException.class).hasMessageContaining("65 different threads");
    }

    @Test
    void holds255BlocksAtMost() throws Exception {
        StitchBlock block = block(RED, stitch(0, 0), stitch(1, 0));

        assertThat(read(write(new StitchPlan(Collections.nCopies(255, block)), "")).plan().blocks()).hasSize(255);
        assertThatThrownBy(() -> write(new StitchPlan(Collections.nCopies(256, block)), ""))
                .isInstanceOf(DesignEncodingException.class).hasMessageContaining("256 color blocks");
    }

    @Test
    void refusesPlansThatMakeNoSense() {
        assertThatThrownBy(() -> write(plan(block(RED, jump(1, 1))), "")).hasMessageContaining("no stitches");
        assertThatThrownBy(() -> write(plan(block(RED, stitch(0, 0), jump(1e300, 0))), ""))
                .isInstanceOf(DesignEncodingException.class).hasMessageContaining("1.6 m");
    }

    @Test
    void longRunsStayWithinTheSegmentLimitOfTheFullForm() throws Exception {
        List<Command> commands = IntStream.range(0, 70_000).mapToObj(i -> stitch(i % 1000 / 10.0, 0)).toList();
        StitchPlan plan = plan(new StitchBlock(RED, commands));

        assertThat(read(new PesCodec(PesForm.FULL).write(plan, new WriteOptions(""))).plan()).isEqualTo(plan);
    }

    @ParameterizedTest
    @CsvSource({"Émilie, Emilie", "'日本 1', __ 1", "A name that is far too long, A name that is f", "'', ''"})
    void storesANameTheMachineCanShow(String name, String expected) throws Exception {
        assertThat(read(write(SMALL, name)).name()).isEqualTo(expected);
    }

    @Test
    void acceptsOddButCompleteFiles() throws Exception {
        StitchBlock block = readStitches("0000" + "a000a000" + "a000a000" + "a00aa000" + "0000" + "0000" + "900a00");

        assertThat(block.commands()).containsExactly(stitch(0, 0), trim(), trim(), trim(), jump(1, 0), stitch(1, 0),
                stitch(1, 0), jump(2, 0));
    }

    @Test
    void warnsWhenColorsAndBlocksDisagree() throws Exception {
        byte[] file = write(SMALL, "");
        file[PEC + 48] = 0;
        assertThat(read(file).warnings()).singleElement().asString().contains("placeholder");
        file[PEC + 48] = 2;
        assertThat(read(file).warnings()).singleElement().asString().contains("uses only 2");
        file[PEC + 48] = 1;
        file[PEC + 49] = 99;
        assertThat(read(file).warnings()).singleElement().asString().contains("Block 1");
    }

    @Test
    void warnsWhenTheStitchesEndTooEarly() throws Exception {
        byte[] file = write(SMALL, "");
        file[PEC + 528 + 4] = (byte) 0xFF;

        assertThat(read(file).warnings()).anyMatch(warning -> warning.contains("may be missing"));
    }

    @Test
    void readsFromTheMiddleOfABufferWithoutMovingIt() throws Exception {
        byte[] file = write(SMALL, "Emma");
        ByteBuffer data = ByteBuffer.allocate(file.length + 7).position(7).put(file).position(7);

        assertThat(CODEC.read(data).plan()).isEqualTo(SMALL);
        assertThat(data.position()).isEqualTo(7);
    }

    @Test
    void refusesOtherFiles() {
        assertThatThrownBy(() -> read(new byte[0])).isInstanceOf(DesignFormatException.class);
        assertThatThrownBy(() -> read("LA:Something else entirely".getBytes(StandardCharsets.US_ASCII)))
                .isInstanceOf(DesignFormatException.class).hasMessage("This isn't a PES file");
    }

    @ParameterizedTest
    @EnumSource(PesForm.class)
    void truncationNeverCrashesTheReader(PesForm form) throws Exception {
        byte[] file = new PesCodec(form).write(SMALL, new WriteOptions("Emma"));
        int stitchesEnd = file.length - 3 * PecThumbnail.SIZE;
        for (int length = 0; length < file.length; length++) {
            byte[] part = Arrays.copyOf(file, length);
            if (length < stitchesEnd) {
                assertThatThrownBy(() -> read(part)).as("%d bytes", length).isInstanceOf(DesignFormatException.class);
            } else {
                assertThat(read(part).plan()).isEqualTo(SMALL);
            }
        }
    }

    @Test
    void randomDamageNeverCrashesTheReader() throws Exception {
        byte[] file = new PesCodec(PesForm.FULL).write(SMALL, new WriteOptions("Emma"));
        Random random = new Random(1);
        for (int round = 0; round < 20_000; round++) {
            byte[] damaged = file.clone();
            for (int i = 0; i < 1 + round % 4; i++) {
                damaged[random.nextInt(damaged.length)] = (byte) random.nextInt(256);
            }
            try {
                assertThat(read(damaged).plan().blocks()).isNotEmpty();
            } catch (DesignFormatException e) {
                assertThat(e.offset()).isBetween(0L, (long) file.length);
            }
        }
    }

    @Test
    void refusesFilesThatWouldFillTheMemory() throws Exception {
        assertThatThrownBy(() -> readStitches("feb001".repeat(1_000))).hasMessageContaining("thread changes");
        assertThatThrownBy(() -> readStitches("0101".repeat(2_000_001))).hasMessageContaining("too many stitches");
    }

    private static StitchBlock readStitches(String hex) throws Exception {
        byte[] file = write(plan(block(RED, stitch(0, 0))), "");
        byte[] stitches = HexFormat.of().parseHex(hex + "ff");
        byte[] spliced = Arrays.copyOf(file, PEC + 528 + stitches.length);
        System.arraycopy(stitches, 0, spliced, PEC + 528, stitches.length);
        spliced[PEC + 514] = (byte) (16 + stitches.length);
        DecodedDesign design = read(spliced);
        assertThat(design.warnings()).isEmpty();
        return design.plan().blocks().getFirst();
    }

    private static List<Integer> inkRows(byte[] thumbnail) {
        return Stream.iterate(0, row -> row < PecThumbnail.HEIGHT, row -> row + 1)
                .filter(row -> !hex(thumbnail, row * PecThumbnail.STRIDE, PecThumbnail.STRIDE).matches("0+"))
                .toList();
    }

    private static byte[] write(StitchPlan plan, String name) throws DesignEncodingException {
        return CODEC.write(plan, new WriteOptions(name));
    }

    private static DecodedDesign read(byte[] file) throws DesignFormatException {
        return CODEC.read(ByteBuffer.wrap(file));
    }

    private static String ascii(byte[] file, int from, int length) {
        return new String(file, from, length, StandardCharsets.US_ASCII);
    }

    private static String hex(byte[] file, int from, int length) {
        return HexFormat.of().formatHex(file, from, from + length);
    }
}
