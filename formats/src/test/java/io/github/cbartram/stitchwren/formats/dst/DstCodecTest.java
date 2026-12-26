// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.dst;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class DstCodecTest {
    private static final DstCodec CODEC = new DstCodec();
    private static final int HEADER = 512;
    private static final StitchPlan SMALL = plan(
            List.of(jump(-5, -4), stitch(-5, -4), stitch(5, -4), new Command.Trim(), jump(0, 0), stitch(0, 0)),
            List.of(jump(5, 4), stitch(5, 4), stitch(-5, 4)));

    @Test
    void everyMoveSurvivesARecord() {
        for (int move = -DstRecord.MAX_MOVE; move <= DstRecord.MAX_MOVE; move++) {
            int record = DstRecord.encode(move, -move, DstRecord.STITCH);

            assertThat(DstRecord.dx(record)).isEqualTo(move);
            assertThat(DstRecord.dy(record)).isEqualTo(-move);
            assertThat(DstRecord.kind(record)).isEqualTo(DstRecord.STITCH);
            assertThat(Integer.bitCount(record & ~DstRecord.STITCH)).isLessThanOrEqualTo(10);
        }
        assertThatThrownBy(() -> DstRecord.encode(122, 0, DstRecord.STITCH)).hasMessageContaining("122");
    }

    @Test
    void writesYPointingUp() {
        assertThat(DstRecord.encode(1, 0, DstRecord.STITCH)).isEqualTo(0x010003);
        assertThat(DstRecord.encode(0, -1, DstRecord.STITCH)).as("up").isEqualTo(0x800003);
        assertThat(DstRecord.encode(0, 1, DstRecord.STITCH)).as("down").isEqualTo(0x400003);
    }

    @Test
    void readsBackTheSamePlan() throws Exception {
        byte[] file = CODEC.write(SMALL, new WriteOptions("Emma"));

        DecodedDesign design = read(file);

        assertThat(design.plan()).isEqualTo(SMALL);
        assertThat(design.name()).isEqualTo("Emma");
        assertThat(design.warnings()).singleElement().asString().contains("thread colors");
        assertThat(new String(file, 0, 512, StandardCharsets.US_ASCII).strip()).isEqualTo(String.join("\r",
                "LA:Emma            ", "ST:     13", "CO:  1", "+X:   50", "-X:   50", "+Y:   40", "-Y:   40",
                "AX:-   50", "AY:-   40", "MX:+    0", "MY:+    0", "PD:******", "\u001a").strip());
    }

    @ParameterizedTest
    @ValueSource(doubles = {12.1, 12.2, 24.2, 36.3, 90})
    void splitsLongStitchesWithoutInventingTrims(double length) throws Exception {
        List<Command> commands =
                read(CODEC.write(plan(List.of(stitch(0, 0), stitch(length, -length))), new WriteOptions("")))
                        .plan().blocks().getFirst().commands();

        assertThat(commands).allMatch(Command.Stitch.class::isInstance).last().isEqualTo(stitch(length, -length));
        assertThat(commands).hasSize(1 + (int) Math.ceil(Math.round(length * 10) / 121.0));
    }

    @Test
    void shortJumpsAreNotTrimsButLongRunsAre() throws Exception {
        StitchPlan near = plan(List.of(stitch(0, 0), jump(20, 0), stitch(20, 0)));
        StitchPlan far = plan(List.of(stitch(0, 0), jump(40, 0), stitch(40, 0)));

        assertThat(read(CODEC.write(near, new WriteOptions(""))).plan()).isEqualTo(near);
        assertThat(read(CODEC.write(far, new WriteOptions(""))).plan().blocks().getFirst().commands())
                .containsExactly(stitch(0, 0), new Command.Trim(), jump(40, 0), stitch(40, 0));
    }

    /** Designs with trims, long jumps, long stitches, thread changes, and a jump at the end. */
    private static Stream<StitchPlan> designsToCut() {
        return Stream.of(
                SMALL,
                plan(List.of(stitch(0, 0), stitch(90, -90), jump(-80, 40), stitch(-80, 40), stitch(-79, 40))),
                plan(List.of(stitch(0, 0), stitch(1, 1)), List.of(), List.of(stitch(2, 2), new Command.Trim()),
                        List.of(new Command.Trim(), stitch(3, 3), jump(60, 60))),
                plan(IntStream.range(0, 40)
                        .mapToObj(i -> i % 4 == 3 ? new Command.Trim() : stitch(i % 7, i % 5)).toList()));
    }

    @ParameterizedTest
    @MethodSource("designsToCut")
    void cuttingAtAnyByteIsRefusedOrWarned(StitchPlan plan) throws Exception {
        byte[] file = CODEC.write(plan, new WriteOptions("Emma"));
        DecodedDesign whole = read(file);
        assertThat(whole.warnings()).noneMatch(DstCodecTest::saysIncomplete);

        for (int length = 0; length < file.length; length++) {
            byte[] part = Arrays.copyOf(file, length);
            if (length == file.length - 3) {
                // Only the end record is gone, so every move is still there.
                assertThat(read(part).plan()).isEqualTo(whole.plan());
                assertThat(read(part).warnings()).anyMatch(DstCodecTest::saysIncomplete);
            } else {
                assertThatThrownBy(() -> read(part)).as("%d bytes", length).isInstanceOf(DesignFormatException.class);
            }
        }
    }

    /**
     * Other programs count differently, so the count in a header can happen to match a cut file. Here the header
     * claims every possible number of records in turn, and the file is cut at every byte.
     */
    @ParameterizedTest
    @MethodSource("designsToCut")
    void aCutThatMatchesTheHeaderCountIsStillWarned(StitchPlan plan) throws Exception {
        byte[] file = CODEC.write(plan, new WriteOptions("Emma"));
        int records = (file.length - HEADER) / 3;

        for (int count = 0; count <= records + 1; count++) {
            byte[] changed = withCount(file, count);
            for (int length = 0; length < file.length; length++) {
                int kept = (length - HEADER) / 3;
                boolean readable = length > HEADER && (length - HEADER) % 3 == 0
                        && (kept == count || kept == count - 1);
                byte[] part = Arrays.copyOf(changed, length);
                if (readable) {
                    assertThat(read(part).warnings()).as("%d bytes, ST %d", length, count)
                            .anyMatch(DstCodecTest::saysIncomplete);
                } else {
                    assertThatThrownBy(() -> read(part)).as("%d bytes, ST %d", length, count)
                            .isInstanceOf(DesignFormatException.class);
                }
            }
        }
    }

    @Test
    void readsAFileWithoutAnEndRecordWhenTheCountMatches() throws Exception {
        StitchPlan plan = plan(List.of(stitch(0, 0), stitch(5, 0), jump(20, 0)));
        byte[] file = CODEC.write(plan, new WriteOptions("Emma"));
        byte[] open = Arrays.copyOf(file, file.length - 3);
        int records = (open.length - HEADER) / 3;

        for (int count : new int[] {records, records + 1}) {
            DecodedDesign design = read(withCount(open, count));

            assertThat(design.plan()).isEqualTo(plan);
            assertThat(design.name()).isEqualTo("Emma");
            assertThat(design.warnings()).filteredOn(DstCodecTest::saysIncomplete).hasSize(1);
        }
    }

    @Test
    void refusesAFileWithoutAnEndRecordAndWithoutACount() throws Exception {
        byte[] file = CODEC.write(SMALL, new WriteOptions("Emma"));
        byte[] open = Arrays.copyOf(file, file.length - 3);
        open[new String(open, StandardCharsets.ISO_8859_1).indexOf("ST:")] = 'X';

        assertThatThrownBy(() -> read(open)).hasMessageContaining("incomplete");
    }

    @Test
    void randomDamageNeverCrashesTheReader() throws Exception {
        byte[] file = CODEC.write(SMALL, new WriteOptions("Emma"));
        Random random = new Random(1);
        for (int round = 0; round < 20_000; round++) {
            byte[] damaged = Arrays.copyOf(file, round % 2 == 0 ? file.length : random.nextInt(file.length + 1));
            for (int i = 0; i < 1 + round % 8 && damaged.length > 0; i++) {
                // Half of the damage goes into the records, which are a small part of the file.
                int from = i % 2 == 0 && damaged.length > HEADER ? HEADER : 0;
                damaged[from + random.nextInt(damaged.length - from)] = (byte) random.nextInt(256);
            }
            readOrRefuse(damaged);
        }
    }

    @Test
    void randomInputNeverCrashesTheReader() throws Exception {
        byte[] header = Arrays.copyOf(CODEC.write(SMALL, new WriteOptions("Emma")), HEADER);
        Random random = new Random(2);
        for (int round = 0; round < 20_000; round++) {
            byte[] input = new byte[random.nextInt(HEADER + 300)];
            random.nextBytes(input);
            readOrRefuse(input);
            // The same bytes behind a proper header reach the record decoder.
            byte[] records = new byte[random.nextInt(300)];
            random.nextBytes(records);
            byte[] file = Arrays.copyOf(header, HEADER + records.length);
            System.arraycopy(records, 0, file, HEADER, records.length);
            readOrRefuse(withCount(file, records.length / 3));
        }
    }

    @Test
    void refusesFilesThatWouldFillTheMemory() throws Exception {
        assertThatThrownBy(() -> read(withRecords("0000c3", 1_000))).hasMessageContaining("thread changes");
        assertThatThrownBy(() -> read(withRecords("010003", 2_000_001))).hasMessageContaining("too many stitches");
    }

    private static void readOrRefuse(byte[] file) {
        try {
            assertThat(read(file).plan().blocks()).isNotEmpty();
        } catch (DesignFormatException e) {
            assertThat(e.offset()).isBetween(0L, (long) file.length);
        }
    }

    private static byte[] withRecords(String record, int times) throws Exception {
        byte[] header = Arrays.copyOf(CODEC.write(SMALL, new WriteOptions("")), HEADER);
        byte[] records = HexFormat.of().parseHex(record.repeat(times));
        byte[] file = Arrays.copyOf(header, HEADER + records.length);
        System.arraycopy(records, 0, file, HEADER, records.length);
        return file;
    }

    /** A copy whose header states another number of records, in the same seven places. */
    private static byte[] withCount(byte[] file, int count) {
        byte[] changed = file.clone();
        byte[] digits = String.format(Locale.ROOT, "%7d", count).getBytes(StandardCharsets.US_ASCII);
        int at = new String(file, StandardCharsets.ISO_8859_1).indexOf("ST:") + 3;
        System.arraycopy(digits, 0, changed, at, digits.length);
        return changed;
    }

    private static boolean saysIncomplete(String warning) {
        return warning.contains("may be incomplete");
    }

    private static DecodedDesign read(byte[] file) throws DesignFormatException {
        return CODEC.read(ByteBuffer.wrap(file));
    }

    @SafeVarargs
    private static StitchPlan plan(List<Command>... blocks) {
        return new StitchPlan(IntStream.range(0, blocks.length)
                .mapToObj(i -> new StitchBlock(PecPalette.placeholder(i), blocks[i])).toList());
    }

    private static Command stitch(double x, double y) {
        return new Command.Stitch(new Point(x, y));
    }

    private static Command jump(double x, double y) {
        return new Command.Jump(new Point(x, y));
    }
}
