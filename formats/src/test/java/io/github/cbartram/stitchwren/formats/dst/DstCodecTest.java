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
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DstCodecTest {
    private static final DstCodec CODEC = new DstCodec();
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

    @Test
    void truncationNeverCrashesTheReader() throws Exception {
        byte[] file = CODEC.write(SMALL, new WriteOptions("Emma"));
        for (int length = 0; length < file.length; length++) {
            byte[] part = Arrays.copyOf(file, length);
            assertThatThrownBy(() -> read(part)).as("%d bytes", length).isInstanceOf(DesignFormatException.class);
        }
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
