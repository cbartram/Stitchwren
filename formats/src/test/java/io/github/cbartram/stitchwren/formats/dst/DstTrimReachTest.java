// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.dst;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The three jumps of a trim go no farther than the design does, so that they stay inside of the sewing field. */
class DstTrimReachTest {
    @Test
    void aTrimAtAnEdgeStaysInside() throws Exception {
        List<Command> commands = new ArrayList<>();
        for (Point edge : List.of(new Point(50, 50), new Point(-50, -50), new Point(50, -50), new Point(0, 0))) {
            commands.add(new Command.Jump(edge));
            commands.add(new Command.Stitch(edge));
            commands.add(new Command.Trim());
        }
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "", "", ""), commands)));

        byte[] bytes = new DstCodec().write(plan, new WriteOptions("a"));

        int x = 0;
        int y = 0;
        for (int at = 512; at < bytes.length; at += 3) {
            int record = (bytes[at] & 0xFF) << 16 | (bytes[at + 1] & 0xFF) << 8 | bytes[at + 2] & 0xFF;
            if (DstRecord.kind(record) == DstRecord.END) {
                break;
            }
            x += DstRecord.dx(record);
            y += DstRecord.dy(record);
            assertThat(x).isBetween(-500, 500);
            assertThat(y).isBetween(-500, 500);
        }
        assertThat(new DstCodec().read(ByteBuffer.wrap(bytes)).plan().blocks().getFirst().commands())
                .filteredOn(command -> command instanceof Command.Trim).hasSize(4);
    }
}
